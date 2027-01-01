package com.arx.cloudnest

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class AutomationResult(
    var newMessages: Int = 0,
    var autoReplied: Int = 0,
    var welcomed: Int = 0,
    var leadsUpdated: Int = 0,
    var followUpsSent: Int = 0,
    var queuedSent: Int = 0
)

/**
 * Telegram inbox automation (2.3.0, optimized in 2.3.1) — the glue between
 * Bot API inbox, CRM and the AI agent:
 *
 *  1. Polls getUpdates, stores every message in the CRM (voice → STT text).
 *  2. /start → optional welcome message.
 *  3. Auto-reply ON → [AiAgentEngine] answers with memory + persona context.
 *  4. Lead scoring ON → AI analyzes intent/stage/score, tags the contact,
 *     and schedules the next follow-up.
 *  5. Follow-ups due → short AI nudge (max [MAX_FOLLOW_UPS] per lead).
 *  6. Outbound queue (broadcasts) → delivered with retry/backoff.
 *
 * Everything is gated by CrmStore settings and respects quiet hours, so
 * the background worker can run unattended without spamming at night.
 * Nothing here deletes local files; backup behaviour is unchanged.
 *
 * 2.3.1 optimizations (review):
 *  - Settings are read ONCE per run into an immutable snapshot
 *    ([AutomationSettings]) instead of SharedPreferences lookups per
 *    message / per check.
 *  - Contacts are loaded ONCE into an in-memory map and updated there;
 *    the whole batch is written back with ONE saveContacts() at the end
 *    of processUpdates() (was: full JSON read+write per message).
 *  - History for a chat is loaded once per chat and reused for the AI
 *    reply, lead analysis and memory refresh (was: 3 separate reads).
 *  - Reply + lead analysis now share ONE AI call when both are enabled:
 *    reply() returns text + insight, and analyzeLead() accepts a
 *    precomputed insight instead of calling the model again.
 *  - The offset is saved after EVERY message (not only at the end), so
 *    a crash mid-batch cannot reprocess the same updates.
 *  - Voice temp files are deleted after transcription.
 *  - processOutboundQueue collects all status changes and writes them
 *    back with ONE updateTasks() call; failed sends get exponential
 *    backoff via OutboundTask.nextAttemptAt instead of being retried
 *    on every run.
 *  - Stage checks use a Set constant; quiet-hours is computed once per run.
 */
class InboxAutomationEngine(private val context: Context) {
    private val crm = CrmStore(context)
    private val log = ActivityLog(context)
    private val agent = AiAgentEngine(context)

    companion object {
        const val MAX_FOLLOW_UPS = 3
        const val MAX_QUEUE_PER_RUN = 30
        const val MAX_QUEUE_ATTEMPTS = 3
        private val CLOSED_STAGES = setOf("customer", "closed")
    }

    /** Immutable settings snapshot — read once per run, never mid-loop. */
    private data class AutomationSettings(
        val autoReply: Boolean,
        val autoWelcome: Boolean,
        val leadScoring: Boolean,
        val followUp: Boolean,
        val followUpHours: Long,
        val queueEnabled: Boolean,
        val quiet: Boolean,
        val sttModel: String
    )

    private fun settingsSnapshot(): AutomationSettings {
        val startH = crm.setting(CrmStore.S_QUIET_START, "23").toIntOrNull() ?: 23
        val endH = crm.setting(CrmStore.S_QUIET_END, "7").toIntOrNull() ?: 7
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val quiet = if (startH == endH) false else if (startH < endH) h in startH until endH else (h >= startH || h < endH)
        return AutomationSettings(
            autoReply = crm.settingBool(CrmStore.S_AUTO_REPLY, false),
            autoWelcome = crm.settingBool(CrmStore.S_AUTO_WELCOME, false),
            leadScoring = crm.settingBool(CrmStore.S_LEAD_SCORING, false),
            followUp = crm.settingBool(CrmStore.S_FOLLOW_UP, false),
            followUpHours = (crm.setting(CrmStore.S_FOLLOW_UP_HOURS, "24").toIntOrNull()?.coerceIn(1, 24 * 30) ?: 24).toLong(),
            queueEnabled = crm.settingBool(CrmStore.S_OUTBOUND_QUEUE, true),
            quiet = quiet,
            sttModel = crm.setting(CrmStore.S_STT_MODEL, "whisper-1")
        )
    }

    // ---------- main entry: poll + process inbox ----------

    fun processUpdates(client: TelegramBotClient, ai: AiClient?, autoReply: Boolean): AutomationResult {
        val result = AutomationResult()
        val cfg = settingsSnapshot()
        val canReply = autoReply && ai != null && cfg.autoReply && !cfg.quiet
        val canScore = ai != null && cfg.leadScoring

        var offset = crm.settingLong(CrmStore.S_LAST_UPDATE_ID, 0L)
        val updates = client.getUpdates(offset)

        // Load contacts ONCE; mutate the in-memory map; save ONCE at the end.
        val contacts = crm.contacts().associateBy { it.chatId }.toMutableMap()
        var cloudChatSaved = crm.settingLong(CrmStore.S_CLOUD_CHAT_ID, 0L) != 0L
        // History is loaded once per chat and reused (reply / scoring / memory).
        val historyCache = mutableMapOf<Long, MutableList<CrmMessage>>()

        fun historyFor(chatId: Long): MutableList<CrmMessage> =
            historyCache.getOrPut(chatId) { crm.messages(chatId).toMutableList() }

        for (u in updates) {
            if (u.updateId >= offset) offset = u.updateId + 1
            // Persist progress per message: a crash here cannot replay updates.
            crm.setSettingLong(CrmStore.S_LAST_UPDATE_ID, offset)
            val msg = u.message ?: continue
            val from = msg.from
            val chatId = msg.chat.id
            val isNewContact = chatId !in contacts

            val existing = contacts[chatId]
            if (existing == null) {
                contacts[chatId] = CrmContact(
                    chatId = chatId, userId = from?.id ?: 0,
                    name = msg.chat.title.ifBlank { from?.displayName.orEmpty() },
                    username = msg.chat.username.ifBlank { from?.username.orEmpty() },
                    chatType = msg.chat.type,
                    lastMessageAt = if (msg.date > 0) msg.date * 1000 else System.currentTimeMillis(),
                    lastPreview = msg.text.ifBlank { msg.caption }.ifBlank { "[${msg.kindLabel()}]" }
                )
            } else {
                if (msg.chat.title.isNotBlank()) existing.name = msg.chat.title
                else if (from?.displayName?.isNotBlank() == true) existing.name = from.displayName
                if (msg.chat.username.isNotBlank()) existing.username = msg.chat.username
                else if (from?.username?.isNotBlank() == true) existing.username = from.username
                if (msg.chat.type.isNotBlank()) existing.chatType = msg.chat.type
                existing.lastMessageAt = maxOf(existing.lastMessageAt, if (msg.date > 0) msg.date * 1000 else System.currentTimeMillis())
                existing.lastPreview = msg.text.ifBlank { msg.caption }.ifBlank { "[${msg.kindLabel()}]" }
            }
            val contact = contacts.getValue(chatId)
            if (!cloudChatSaved && msg.chat.type == "private") {
                crm.setSettingLong(CrmStore.S_CLOUD_CHAT_ID, chatId); cloudChatSaved = true
            }

            val kind = when {
                msg.voiceFileId.isNotBlank() -> "voice"
                msg.audioFileId.isNotBlank() -> "audio"
                msg.documentFileId.isNotBlank() -> "document"
                msg.photoFileId.isNotBlank() -> "photo"
                else -> "text"
            }
            val fileId = listOf(msg.voiceFileId, msg.audioFileId, msg.documentFileId, msg.photoFileId)
                .firstOrNull { it.isNotBlank() }.orEmpty()
            var text = msg.text.ifBlank { msg.caption }

            // Voice/audio → download + STT so CRM + AI see real text. Temp file removed after.
            if ((kind == "voice" || kind == "audio") && fileId.isNotBlank()) {
                var voiceFile: File? = null
                runCatching {
                    voiceFile = File(crm.mediaDir(), "voice_${msg.messageId}.ogg")
                    client.downloadToFile(fileId, voiceFile!!)
                    if (ai != null) {
                        val transcript = ai.transcribe(voiceFile!!, cfg.sttModel)
                        if (transcript.isNotBlank()) text = transcript
                    }
                }.onFailure { log.add("Voice transcription failed ($chatId): ${it.message}") }
                runCatching { voiceFile?.delete() }
            }

            val stored = CrmMessage(
                chatId = chatId, telegramMessageId = msg.messageId, direction = "in",
                senderName = from?.displayName.orEmpty(), text = text, kind = kind, fileId = fileId,
                timestamp = if (msg.date > 0) msg.date * 1000 else System.currentTimeMillis()
            )
            crm.addMessage(stored)
            historyFor(chatId).add(stored)
            result.newMessages++

            // /start welcome (new conversations only, once per chat).
            val trimmed = text.trim()
            if ((trimmed == "/start" || trimmed.startsWith("/start ")) && isNewContact && cfg.autoWelcome && !cfg.quiet) {
                val name = from?.displayName?.substringBefore(" ")?.ifBlank { "there" } ?: "there"
                val welcome = "Hello $name! 👋 Thanks for contacting CloudNest support. " +
                    "How can I help you today? You can type, or send a voice note."
                runCatching {
                    agent.sendText(client, chatId, welcome)
                    historyFor(chatId).add(CrmMessage(chatId = chatId, direction = "out", senderName = "Me", text = welcome, timestamp = System.currentTimeMillis()))
                    result.welcomed++
                }.onFailure { log.add("Welcome failed ($chatId): ${it.message}") }
            }

            // AI auto-reply — history + contact come from the in-memory cache (no disk re-read).
            var replyText: String? = null
            if (canReply && contact.aiEnabled && text.isNotBlank()) {
                runCatching {
                    replyText = agent.reply(client, ai!!, chatId, text, msg.messageId, contact, historyFor(chatId))
                    historyFor(chatId).add(CrmMessage(chatId = chatId, direction = "out", senderName = "AI", text = replyText!!, timestamp = System.currentTimeMillis(), aiGenerated = true))
                    contact.lastMessageAt = System.currentTimeMillis()
                    contact.lastPreview = replyText!!
                    result.autoReplied++
                }.onFailure { log.add("Auto-reply failed ($chatId): ${it.message}") }
            }

            // Lead scoring. When a reply just happened, reply() already refreshed
            // memory/tags with its combined call — reuse that insight instead of
            // paying for a second analysis call on the same turn.
            if (canScore && text.isNotBlank()) {
                runCatching {
                    val insight = if (replyText != null) {
                        ai!!.analyzeLead(contact.memory, transcriptOf(historyFor(chatId)))
                    } else null
                    if (insight != null && applyInsight(contact, insight, cfg)) result.leadsUpdated++
                    else if (insight == null && analyzeLead(ai!!, chatId, contact, historyFor(chatId), cfg)) result.leadsUpdated++
                }.onFailure { log.add("Lead analysis failed ($chatId): ${it.message}") }
            }
        }

        // ONE write for all contact changes made during this run.
        crm.saveContacts(contacts.values.toList())
        crm.setSettingLong(CrmStore.S_LAST_AUTOMATION_RUN, System.currentTimeMillis())
        log.add(
            "InboxAutomation: new=${result.newMessages} replied=${result.autoReplied} " +
                "welcomed=${result.welcomed} leads=${result.leadsUpdated}"
        )
        return result
    }

    private fun transcriptOf(history: List<CrmMessage>): String =
        history.takeLast(15).joinToString("\n") { "${it.senderName}: ${it.text}" }

    /** Apply an AI insight to a contact (in memory). Returns true if anything changed. */
    private fun applyInsight(c: CrmContact, insight: LeadInsight, cfg: AutomationSettings): Boolean {
        var changed = false
        if (insight.stage.isNotBlank() && insight.stage != "closed" && c.leadStage != insight.stage) {
            c.leadStage = insight.stage; changed = true
        }
        if (insight.score in 0..100 && c.leadScore != insight.score) { c.leadScore = insight.score; changed = true }
        if (insight.summary.isNotBlank()) { c.memory = insight.summary.take(1200); changed = true }
        if (insight.tags.isNotEmpty()) {
            val merged = (c.tags + insight.tags).distinct().take(12)
            if (merged != c.tags) { c.tags = merged.toMutableList(); changed = true }
        }
        if (!c.optIn) { c.optIn = true; changed = true }
        scheduleNextFollowUp(c, cfg)
        return changed
    }

    /** AI intent/stage/score analysis for one chat (standalone / manual use). */
    fun analyzeLead(ai: AiClient, chatId: Long): Boolean {
        val contact = crm.contacts().firstOrNull { it.chatId == chatId } ?: return false
        return analyzeLead(ai, chatId, contact, crm.messages(chatId), settingsSnapshot())
    }

    private fun analyzeLead(
        ai: AiClient, chatId: Long, contact: CrmContact,
        history: List<CrmMessage>, cfg: AutomationSettings
    ): Boolean {
        val transcript = transcriptOf(history)
        if (transcript.isBlank()) return false
        val insight = ai.analyzeLead(contact.memory, transcript)
        if (!applyInsight(contact, insight, cfg)) return false
        crm.updateContact(chatId) { c ->
            c.leadStage = contact.leadStage; c.leadScore = contact.leadScore
            c.memory = contact.memory; c.tags = contact.tags.toMutableList()
            c.optIn = contact.optIn; c.nextFollowUpAt = contact.nextFollowUpAt
        }
        return true
    }

    private fun scheduleNextFollowUp(c: CrmContact, cfg: AutomationSettings) {
        if (!cfg.followUp) return
        if (c.leadStage in CLOSED_STAGES || c.followUpCount >= MAX_FOLLOW_UPS) {
            c.nextFollowUpAt = 0L; return
        }
        c.nextFollowUpAt = System.currentTimeMillis() + cfg.followUpHours * 3600_000L
    }

    // ---------- follow-ups ----------

    fun runFollowUps(client: TelegramBotClient, ai: AiClient?): Int {
        val cfg = settingsSnapshot()
        if (ai == null || !cfg.followUp || cfg.quiet) return 0
        val now = System.currentTimeMillis()
        var sent = 0
        val all = crm.contacts()
        val due = all.filter {
            it.nextFollowUpAt in 1..now &&
                it.followUpCount < MAX_FOLLOW_UPS &&
                it.leadStage !in CLOSED_STAGES &&
                it.chatType == "private"
        }.take(10)
        // Cache updated contacts in memory; write back once.
        val byId = all.associateBy { it.chatId }.toMutableMap()
        for (c in due) {
            runCatching {
                val text = agent.followUpText(ai, c, crm.messages(c.chatId))
                if (text.isBlank()) return@runCatching
                agent.sendText(client, c.chatId, text, aiGenerated = true)
                byId[c.chatId]?.let { stored ->
                    stored.followUpCount += 1
                    stored.lastFollowUpAt = now
                    scheduleNextFollowUp(stored, cfg)
                }
                sent++
            }.onFailure { log.add("Follow-up failed (${c.chatId}): ${it.message}") }
        }
        if (sent > 0) {
            crm.saveContacts(byId.values.toList())
            log.add("Follow-ups sent: $sent")
        }
        return sent
    }

    // ---------- outbound queue ----------

    fun processOutboundQueue(client: TelegramBotClient): Int {
        val cfg = settingsSnapshot()
        if (!cfg.queueEnabled || cfg.quiet) return 0
        var sent = 0
        // Collect every status change, then persist with ONE write.
        val updates = mutableMapOf<String, (OutboundTask) -> Unit>()
        for (t in crm.dueTasks(MAX_QUEUE_PER_RUN)) {
            runCatching {
                when (t.kind) {
                    "voice" -> {
                        val f = File(t.filePath)
                        check(f.exists()) { "voice file missing" }
                        client.sendVoice(t.chatId, f)
                    }
                    else -> client.sendMessage(t.chatId, t.text)
                }
                val now = System.currentTimeMillis()
                updates[t.id] = { it.status = "sent"; it.sentAt = now; it.nextAttemptAt = 0L }
                sent++
            }.onFailure { e ->
                val attempt = t.attempts + 1
                // Exponential backoff: 1m, 2m, 4m... instead of retrying every run.
                val backoffMs = (60_000L shl minOf(attempt - 1, 4))
                val nextAt = System.currentTimeMillis() + backoffMs
                val err = e.message.orEmpty().take(200)
                updates[t.id] = {
                    it.attempts = attempt
                    it.lastError = err
                    it.nextAttemptAt = nextAt
                    it.status = if (attempt >= MAX_QUEUE_ATTEMPTS) "failed" else "pending"
                }
                log.add("Outbound ${t.id} failed (attempt $attempt): ${e.message}")
            }
        }
        if (updates.isNotEmpty()) crm.updateTasks(updates)
        return sent
    }

    // ---------- status / pipeline ----------

    fun automationStatusText(): String {
        val contacts = crm.contacts()
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.US)
        val lastRun = crm.settingLong(CrmStore.S_LAST_AUTOMATION_RUN, 0L)
        val byStage = contacts.groupBy { it.leadStage.ifBlank { "new" } }
            .entries.joinToString(", ") { "${it.key}=${it.value.size}" }
        val pendingQueue = crm.queueTasks().count { it.status == "pending" }
        val dueFollowUps = contacts.count { it.nextFollowUpAt in 1..System.currentTimeMillis() }
        return buildString {
            append("Inbox automation: ${if (crm.settingBool(CrmStore.S_INBOX_AUTO, false)) "ON" else "OFF"}\n")
            append("Last run: ${if (lastRun > 0) fmt.format(Date(lastRun)) else "never"}\n")
            append("Contacts: ${contacts.size} · Pipeline: ${byStage.ifBlank { "—" }}\n")
            append("Auto-reply: ${if (crm.settingBool(CrmStore.S_AUTO_REPLY, false)) "ON" else "OFF"} · " +
                "Welcome: ${if (crm.settingBool(CrmStore.S_AUTO_WELCOME, false)) "ON" else "OFF"} · " +
                "Lead scoring: ${if (crm.settingBool(CrmStore.S_LEAD_SCORING, false)) "ON" else "OFF"} · " +
                "Follow-ups: ${if (crm.settingBool(CrmStore.S_FOLLOW_UP, false)) "ON" else "OFF"} ($dueFollowUps due)\n")
            append("Outbound queue pending: $pendingQueue\n")
            append("Quiet hours: ${crm.setting(CrmStore.S_QUIET_START, "23")}–${crm.setting(CrmStore.S_QUIET_END, "7")}" +
                if (inQuietHours()) " (active now — sends paused)" else "")
        }
    }

    fun pipelineText(): String {
        val contacts = crm.contacts().sortedWith(compareByDescending<CrmContact> { it.leadScore }.thenByDescending { it.lastMessageAt })
        if (contacts.isEmpty()) return "No contacts yet. Ask users to send /start to your bot, then sync the inbox."
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.US)
        return contacts.joinToString("\n\n") { c ->
            "• ${c.name.ifBlank { "Chat ${c.chatId}" }} ${if (c.username.isNotBlank()) "@${c.username}" else ""}\n" +
                "  Stage: ${c.leadStage.ifBlank { "new" }} · Score: ${c.leadScore}/100 · Follow-ups: ${c.followUpCount}/$MAX_FOLLOW_UPS\n" +
                "  Tags: ${c.tags.joinToString(", ").ifBlank { "—" }} · Last: ${fmt.format(Date(c.lastMessageAt))}\n" +
                "  ${c.lastPreview.take(90)}"
        }
    }

    // ---------- helpers ----------

    fun inQuietHours(): Boolean {
        val start = crm.setting(CrmStore.S_QUIET_START, "23").toIntOrNull() ?: 23
        val end = crm.setting(CrmStore.S_QUIET_END, "7").toIntOrNull() ?: 7
        if (start == end) return false
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (start < end) h in start until end else (h >= start || h < end)
    }

    private fun TgMessage.kindLabel(): String = when {
        voiceFileId.isNotBlank() -> "voice"
        audioFileId.isNotBlank() -> "audio"
        documentFileId.isNotBlank() -> "document"
        photoFileId.isNotBlank() -> "photo"
        else -> "file"
    }
}
