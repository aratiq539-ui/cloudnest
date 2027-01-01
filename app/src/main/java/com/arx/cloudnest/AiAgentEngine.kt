package com.arx.cloudnest

import android.content.Context
import java.io.File
import java.util.UUID

/**
 * AI Agent engine (2.3.0, optimized in 2.3.1).
 *
 * One place that owns "how the agent talks": builds the system prompt from
 * the user persona + CRM memory + tags + lead stage, calls the configured
 * OpenAI-compatible model, sends the reply through the Telegram Bot API,
 * records it in the CRM, refreshes memory/tags, and optionally speaks the
 * reply as a voice note (TTS). Used by both the manual UI buttons and the
 * background [InboxAutomationWorker].
 *
 * The API key stays in [SecureStore] (Android Keystore encrypted); this
 * class only reads it. No key is ever bundled in the APK.
 *
 * 2.3.1 optimizations (review):
 *  - ONE AiClient per run is created by the caller and passed in, instead
 *    of re-reading the Keystore + settings for every message.
 *  - The caller passes the already-loaded [CrmContact] and history, so
 *    reply() no longer re-reads contacts.json / messages.json from disk.
 *  - Memory refresh and tag suggestion now share ONE AI call
 *    (AiClient.summarizeAndTag) instead of two sequential calls.
 *  - Memory refresh is skipped for very short exchanges (< 3 turns),
 *    which saves API tokens on greetings / one-line chats.
 *  - queueBroadcast writes the whole batch with one read + one write.
 *  - Temp TTS files are deleted after sending; queue ids use UUID
 *    (collision-free, sortable within the same millisecond).
 */
class AiAgentEngine(private val context: Context) {
    private val crm = CrmStore(context)
    private val log = ActivityLog(context)

    companion object {
        fun aiClient(context: Context): AiClient? {
            val secure = SecureStore(context)
            val crm = CrmStore(context)
            val key = secure.get(SecureStore.KEY_AI_API_KEY).trim()
            if (key.isBlank()) return null
            val base = crm.setting(CrmStore.S_AI_BASE_URL, "https://api.openai.com/v1")
            val model = crm.setting(CrmStore.S_AI_MODEL, "gpt-4o-mini")
            return AiClient(base, key, model)
        }

        /** Lead pipeline stages, in order. */
        val LEAD_STAGES = listOf("new", "engaged", "qualified", "interested", "customer", "closed")

        /** Below this many stored turns, memory refresh is skipped (saves tokens). */
        const val MIN_TURNS_FOR_MEMORY = 3
    }

    /** Build the system prompt for a contact from persona + CRM context. */
    fun buildSystemPrompt(contact: CrmContact?): String {
        val persona = crm.setting(
            CrmStore.S_AI_PERSONA,
            "You are a helpful support assistant for CloudNest. Reply in the same language as the user, briefly and politely."
        )
        return buildString {
            append(persona)
            if (contact != null) {
                append("\n\nCustomer name: ").append(contact.name)
                if (contact.memory.isNotBlank()) append("\nCustomer memory:\n").append(contact.memory)
                if (contact.tags.isNotEmpty()) append("\nTags: ").append(contact.tags.joinToString(", "))
                append("\nLead stage: ").append(contact.leadStage.ifBlank { "new" })
                append(" (score ").append(contact.leadScore).append("/100)")
            }
        }
    }

    /**
     * Generate + send an AI reply to [chatId]. The caller supplies the
     * already-created [ai] client, the current [contact] and the recent
     * [history] — so this method does zero extra disk reads before the
     * AI call. Records the outgoing message, refreshes memory/tags with
     * ONE extra AI call (skipped for very short chats), and optionally
     * sends a TTS voice note. Returns the reply text.
     */
    fun reply(
        client: TelegramBotClient,
        ai: AiClient,
        chatId: Long,
        incomingText: String,
        replyTo: Long = 0L,
        contact: CrmContact? = null,
        history: List<CrmMessage> = emptyList()
    ): String {
        val text = ai.chat(
            buildSystemPrompt(contact),
            history.takeLast(12).map { AiChatMessage(if (it.direction == "in") "user" else "assistant", it.text) },
            incomingText
        )
        sendText(client, chatId, text, replyTo, aiGenerated = true)
        // Memory/tags: best-effort, one combined AI call, skipped on tiny chats.
        if (history.size + 2 >= MIN_TURNS_FOR_MEMORY) {
            refreshMemoryAndTags(ai, chatId, contact?.memory.orEmpty(), history + CrmMessage(
                chatId = chatId, direction = "out", senderName = "AI", text = text,
                timestamp = System.currentTimeMillis(), aiGenerated = true
            ))
        }
        if (crm.settingBool(CrmStore.S_VOICE_REPLY, false)) {
            runCatching { sendVoiceReply(client, ai, chatId, text) }
        }
        return text
    }

    /** Send plain text and record it as an outgoing CRM message. */
    fun sendText(client: TelegramBotClient, chatId: Long, text: String, replyTo: Long = 0L, aiGenerated: Boolean = false) {
        val emojiId = crm.setting(CrmStore.S_CUSTOM_EMOJI_ID, "")
        client.sendMessage(chatId, text, if (replyTo > 0) replyTo else null, emojiId)
        crm.addMessage(
            CrmMessage(
                chatId = chatId, direction = "out", senderName = if (aiGenerated) "AI" else "Me",
                text = text, timestamp = System.currentTimeMillis(), aiGenerated = aiGenerated
            )
        )
        crm.upsertContact(CrmContact(chatId = chatId, lastMessageAt = System.currentTimeMillis(), lastPreview = text))
    }

    /** TTS voice note reply. Returns true when a voice note was sent. Temp file is always removed. */
    fun sendVoiceReply(client: TelegramBotClient, ai: AiClient, chatId: Long, text: String): Boolean {
        val f = File(crm.mediaDir(), "ai_voice_${System.currentTimeMillis()}.mp3")
        return try {
            ai.speechToFile(
                text, f,
                crm.setting(CrmStore.S_TTS_VOICE, "alloy"),
                crm.setting(CrmStore.S_TTS_MODEL, "gpt-4o-mini-tts")
            )
            client.sendVoice(chatId, f)
            true
        } catch (e: Exception) {
            log.add("Voice reply failed for $chatId: ${e.message}")
            false
        } finally {
            runCatching { f.delete() }
        }
    }

    /**
     * Best-effort CRM memory + tag refresh after a conversation turn.
     * ONE AI call produces both the updated memory and the tags
     * ([AiClient.summarizeAndTag]); both fields are written back in a
     * single [CrmStore.updateContact] (one read + one write).
     */
    fun refreshMemoryAndTags(ai: AiClient, chatId: Long, existingMemory: String, history: List<CrmMessage>) {
        runCatching {
            val transcript = history.takeLast(20).joinToString("\n") { "${it.senderName}: ${it.text}" }
            if (transcript.isBlank()) return
            val insight = ai.summarizeAndTag(existingMemory, transcript)
            if (insight.summary.isBlank() && insight.tags.isEmpty()) return
            crm.updateContact(chatId) { c ->
                if (insight.summary.isNotBlank()) c.memory = insight.summary.take(1200)
                if (insight.tags.isNotEmpty()) {
                    c.tags = (c.tags + insight.tags).distinct().take(12).toMutableList()
                }
            }
        }.onFailure { log.add("AI memory refresh failed for $chatId: ${it.message}") }
    }

    /** Generate (but do not send) a short follow-up nudge for a lead. */
    fun followUpText(ai: AiClient, contact: CrmContact, history: List<CrmMessage>): String {
        val transcript = history.takeLast(10)
            .joinToString("\n") { "${it.senderName}: ${it.text}" }
        val prompt = "Write ONE short, polite follow-up message for this customer. " +
            "Reference what they last asked about, add value, end with one clear question. " +
            "Same language as the customer. No greeting repetition, max 60 words.\n\n" +
            "Memory:\n${contact.memory}\n\nRecent conversation:\n$transcript"
        return ai.chat(buildSystemPrompt(contact), emptyList(), prompt).trim()
    }

    /**
     * Queue a broadcast text for the given chats into the outbound queue.
     * Nothing is sent immediately — [InboxAutomationEngine.processOutboundQueue]
     * (manual run or background worker) delivers it, with retry/backoff.
     * The whole batch is written with ONE read + ONE write.
     */
    fun queueBroadcast(chatIds: List<Long>, text: String): Int {
        val now = System.currentTimeMillis()
        val tasks = chatIds.map { id ->
            OutboundTask(
                id = "ob_${now}_${UUID.randomUUID().toString().take(8)}_$id",
                chatId = id, kind = "text", text = text, createdAt = now
            )
        }
        crm.enqueueTasks(tasks)
        log.add("Broadcast queued: ${tasks.size} message(s)")
        return tasks.size
    }
}
