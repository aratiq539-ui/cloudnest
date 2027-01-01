package com.arx.cloudnest

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CrmContact(
    var chatId: Long = 0,
    var userId: Long = 0,
    var name: String = "",
    var username: String = "",
    var chatType: String = "",
    var memory: String = "",
    var tags: MutableList<String> = mutableListOf(),
    var notes: String = "",
    var aiEnabled: Boolean = true,
    var lastMessageAt: Long = 0L,
    var lastPreview: String = "",
    // 2.3.0 lead pipeline + follow-up automation
    var leadStage: String = "new", // new|engaged|qualified|interested|customer|closed
    var leadScore: Int = 0, // 0..100 AI intent score
    var optIn: Boolean = false,
    var followUpCount: Int = 0,
    var nextFollowUpAt: Long = 0L,
    var lastFollowUpAt: Long = 0L
)

data class CrmMessage(
    var chatId: Long = 0,
    var telegramMessageId: Long = 0,
    var direction: String = "in", // in | out
    var senderName: String = "",
    var text: String = "",
    var kind: String = "text", // text|voice|audio|document|photo
    var fileId: String = "",
    var localPath: String = "",
    var timestamp: Long = 0L,
    var aiGenerated: Boolean = false
)

data class CloudManifestEntry(
    var id: String = "",
    var originalName: String = "",
    var size: Long = 0,
    var sha256: String = "",
    var chatId: Long = 0,
    var telegramMessageId: Long = 0,
    var fileId: String = "",
    var uploadedAt: Long = 0,
    var sourceUri: String = "",
    var deletedLocal: Boolean = false,
    var verified: Boolean = false
)

/** A queued outgoing message (broadcast / scheduled send) with retry state. */
data class OutboundTask(
    var id: String = "",
    var chatId: Long = 0,
    var kind: String = "text", // text|voice
    var text: String = "",
    var filePath: String = "",
    var status: String = "pending", // pending|sent|failed
    var attempts: Int = 0,
    var createdAt: Long = 0L,
    var sentAt: Long = 0L,
    var lastError: String = "",
    var nextAttemptAt: Long = 0L // 0 = due now; set with backoff after a failed attempt
)

/**
 * Local CRM + cloud-manifest store (JSON files in app-private storage).
 * Contacts, conversation history, AI memory/tags and the upload manifest
 * for Telegram cloud backups live here. Secrets are NOT stored here —
 * see SecureStore.
 */
class CrmStore(context: Context) {
    private val dir = File(context.filesDir, "crm").apply { mkdirs() }
    private val contactsFile = File(dir, "contacts.json")
    private val messagesFile = File(dir, "messages.json")
    private val manifestFile = File(dir, "cloud_manifest.json")
    private val settingsPrefs = context.applicationContext.getSharedPreferences("cloudnest_crm_settings", Context.MODE_PRIVATE)

    // ---------- Settings (non-secret) ----------
    fun setting(key: String, def: String = ""): String = settingsPrefs.getString(key, def) ?: def
    fun setSetting(key: String, value: String) = settingsPrefs.edit().putString(key, value).apply()
    fun settingBool(key: String, def: Boolean = false): Boolean = settingsPrefs.getBoolean(key, def)
    fun setSettingBool(key: String, value: Boolean) = settingsPrefs.edit().putBoolean(key, value).apply()
    fun settingLong(key: String, def: Long = 0L): Long = settingsPrefs.getLong(key, def)
    fun setSettingLong(key: String, value: Long) = settingsPrefs.edit().putLong(key, value).apply()

    companion object {
        const val S_CLOUD_CHAT_ID = "cloud_chat_id"
        const val S_OWNER_CHAT_ID = "owner_chat_id"
        const val S_BOT_USERNAME = "bot_username"
        const val S_AI_BASE_URL = "ai_base_url"
        const val S_AI_MODEL = "ai_model"
        const val S_AI_PERSONA = "ai_persona"
        const val S_AUTO_REPLY = "ai_auto_reply"
        const val S_VOICE_REPLY = "ai_voice_reply"
        const val S_STT_MODEL = "ai_stt_model"
        const val S_TTS_MODEL = "ai_tts_model"
        const val S_TTS_VOICE = "ai_tts_voice"
        const val S_CUSTOM_EMOJI_ID = "custom_emoji_id"
        const val S_DELETE_AFTER_UPLOAD = "delete_after_upload"
        const val S_LAST_UPDATE_ID = "last_update_id"
        const val S_TG_API_ID = "tg_api_id"
        const val S_TG_ACCOUNT_PHONE = "tg_account_phone"
        const val S_AUTO_BACKUP = "auto_backup_enabled"
        const val S_AUTO_DELETE = "auto_delete_after_upload"
        const val S_TDLIB_SAVED_CHAT_ID = "tdlib_saved_chat_id"
        const val S_TDLIB_USER_ID = "tdlib_user_id"
        const val S_TDLIB_USERNAME = "tdlib_username"
        const val S_TDLIB_PHONE = "tdlib_phone"
        // 2.3.0 inbox automation
        const val S_INBOX_AUTO = "inbox_auto_enabled"
        const val S_AUTO_WELCOME = "auto_welcome"
        const val S_LEAD_SCORING = "lead_scoring_enabled"
        const val S_FOLLOW_UP = "follow_up_enabled"
        const val S_FOLLOW_UP_HOURS = "follow_up_hours"
        const val S_OUTBOUND_QUEUE = "outbound_queue_enabled"
        const val S_QUIET_START = "quiet_hours_start"
        const val S_QUIET_END = "quiet_hours_end"
        const val S_LAST_AUTOMATION_RUN = "last_automation_run"
    }

    // ---------- Contacts ----------
    @Synchronized
    fun contacts(): MutableList<CrmContact> {
        if (!contactsFile.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(contactsFile.readText())
            MutableList(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val tags = mutableListOf<String>()
                o.optJSONArray("tags")?.let { ta -> for (j in 0 until ta.length()) tags.add(ta.optString(j)) }
                CrmContact(o.optLong("chatId"), o.optLong("userId"), o.optString("name"), o.optString("username"),
                    o.optString("chatType"), o.optString("memory"), tags, o.optString("notes"),
                    o.optBoolean("aiEnabled", true), o.optLong("lastMessageAt"), o.optString("lastPreview"),
                    o.optString("leadStage", "new").ifBlank { "new" }, o.optInt("leadScore", 0),
                    o.optBoolean("optIn", false), o.optInt("followUpCount", 0),
                    o.optLong("nextFollowUpAt", 0L), o.optLong("lastFollowUpAt", 0L))
            }
        }.getOrDefault(mutableListOf())
    }

    @Synchronized
    fun saveContacts(list: List<CrmContact>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().put("chatId", c.chatId).put("userId", c.userId).put("name", c.name)
                .put("username", c.username).put("chatType", c.chatType).put("memory", c.memory)
                .put("tags", JSONArray(c.tags)).put("notes", c.notes).put("aiEnabled", c.aiEnabled)
                .put("lastMessageAt", c.lastMessageAt).put("lastPreview", c.lastPreview)
                .put("leadStage", c.leadStage).put("leadScore", c.leadScore).put("optIn", c.optIn)
                .put("followUpCount", c.followUpCount).put("nextFollowUpAt", c.nextFollowUpAt)
                .put("lastFollowUpAt", c.lastFollowUpAt))
        }
        contactsFile.writeText(arr.toString())
    }

    @Synchronized
    fun upsertContact(c: CrmContact): CrmContact {
        val list = contacts()
        val idx = list.indexOfFirst { it.chatId == c.chatId }
        if (idx >= 0) {
            val old = list[idx]
            if (c.name.isNotBlank()) old.name = c.name
            if (c.username.isNotBlank()) old.username = c.username
            if (c.chatType.isNotBlank()) old.chatType = c.chatType
            old.lastMessageAt = maxOf(old.lastMessageAt, c.lastMessageAt)
            if (c.lastPreview.isNotBlank()) old.lastPreview = c.lastPreview
            saveContacts(list); return old
        }
        list.add(c); saveContacts(list); return c
    }

    @Synchronized
    fun updateContact(chatId: Long, block: (CrmContact) -> Unit) {
        val list = contacts(); val c = list.firstOrNull { it.chatId == chatId } ?: return
        block(c); saveContacts(list)
    }

    // ---------- Messages ----------
    @Synchronized
    fun messages(chatId: Long): List<CrmMessage> {
        if (!messagesFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(messagesFile.readText())
            val out = mutableListOf<CrmMessage>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optLong("chatId") == chatId) out.add(parseMsg(o))
            }
            out.sortedBy { it.timestamp }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun addMessage(m: CrmMessage) {
        val all = mutableListOf<CrmMessage>()
        if (messagesFile.exists()) runCatching {
            val arr = JSONArray(messagesFile.readText())
            for (i in 0 until arr.length()) all.add(parseMsg(arr.getJSONObject(i)))
        }
        if (m.telegramMessageId > 0 && all.any { it.chatId == m.chatId && it.telegramMessageId == m.telegramMessageId && it.direction == m.direction }) return
        all.add(m)
        val trimmed = all.sortedBy { it.timestamp }.takeLast(5000)
        val arr = JSONArray()
        trimmed.forEach { x -> arr.put(JSONObject().put("chatId", x.chatId).put("telegramMessageId", x.telegramMessageId)
            .put("direction", x.direction).put("senderName", x.senderName).put("text", x.text).put("kind", x.kind)
            .put("fileId", x.fileId).put("localPath", x.localPath).put("timestamp", x.timestamp).put("aiGenerated", x.aiGenerated)) }
        messagesFile.writeText(arr.toString())
    }

    private fun parseMsg(o: JSONObject) = CrmMessage(o.optLong("chatId"), o.optLong("telegramMessageId"), o.optString("direction", "in"),
        o.optString("senderName"), o.optString("text"), o.optString("kind", "text"), o.optString("fileId"),
        o.optString("localPath"), o.optLong("timestamp"), o.optBoolean("aiGenerated"))

    // ---------- Cloud manifest ----------
    @Synchronized
    fun manifest(): MutableList<CloudManifestEntry> {
        if (!manifestFile.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(manifestFile.readText())
            MutableList(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                CloudManifestEntry(o.optString("id"), o.optString("originalName"), o.optLong("size"), o.optString("sha256"),
                    o.optLong("chatId"), o.optLong("telegramMessageId"), o.optString("fileId"), o.optLong("uploadedAt"),
                    o.optString("sourceUri"), o.optBoolean("deletedLocal"), o.optBoolean("verified"))
            }
        }.getOrDefault(mutableListOf())
    }

    @Synchronized
    fun saveManifest(list: List<CloudManifestEntry>) {
        val arr = JSONArray()
        list.forEach { e -> arr.put(JSONObject().put("id", e.id).put("originalName", e.originalName).put("size", e.size)
            .put("sha256", e.sha256).put("chatId", e.chatId).put("telegramMessageId", e.telegramMessageId)
            .put("fileId", e.fileId).put("uploadedAt", e.uploadedAt).put("sourceUri", e.sourceUri)
            .put("deletedLocal", e.deletedLocal).put("verified", e.verified)) }
        manifestFile.writeText(arr.toString())
    }

    @Synchronized
    fun addManifest(e: CloudManifestEntry) { val l = manifest(); l.add(e); saveManifest(l) }

    // ---------- Outbound queue (2.3.0) ----------
    private val queueFile = File(dir, "outbound_queue.json")

    @Synchronized
    fun queueTasks(): MutableList<OutboundTask> {
        if (!queueFile.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(queueFile.readText())
            MutableList(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                OutboundTask(o.optString("id"), o.optLong("chatId"), o.optString("kind", "text"),
                    o.optString("text"), o.optString("filePath"), o.optString("status", "pending"),
                    o.optInt("attempts", 0), o.optLong("createdAt", 0L), o.optLong("sentAt", 0L),
                    o.optString("lastError", ""), o.optLong("nextAttemptAt", 0L))
            }
        }.getOrDefault(mutableListOf())
    }

    @Synchronized
    fun saveQueue(list: List<OutboundTask>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().put("id", t.id).put("chatId", t.chatId).put("kind", t.kind)
                .put("text", t.text).put("filePath", t.filePath).put("status", t.status)
                .put("attempts", t.attempts).put("createdAt", t.createdAt).put("sentAt", t.sentAt)
                .put("lastError", t.lastError).put("nextAttemptAt", t.nextAttemptAt))
        }
        queueFile.writeText(arr.toString())
    }

    @Synchronized
    fun enqueueTask(t: OutboundTask) {
        val list = queueTasks()
        if (list.any { it.id == t.id }) return
        list.add(t); saveQueue(list)
    }

    @Synchronized
    fun updateTask(id: String, block: (OutboundTask) -> Unit) {
        val list = queueTasks(); val t = list.firstOrNull { it.id == id } ?: return
        block(t); saveQueue(list)
    }

    /** Insert many tasks with ONE read + ONE write (broadcast path). */
    @Synchronized
    fun enqueueTasks(tasks: List<OutboundTask>) {
        if (tasks.isEmpty()) return
        val list = queueTasks()
        val ids = list.mapTo(HashSet()) { it.id }
        var added = false
        for (t in tasks) if (ids.add(t.id)) { list.add(t); added = true }
        if (added) saveQueue(list)
    }

    /** Apply many updates with ONE read + ONE write (queue drain path). */
    @Synchronized
    fun updateTasks(updates: Map<String, (OutboundTask) -> Unit>) {
        if (updates.isEmpty()) return
        val list = queueTasks()
        var changed = false
        for (t in list) updates[t.id]?.let { it(t); changed = true }
        if (changed) saveQueue(list)
    }

    /** Pending tasks oldest-first that are due now, capped per run. */
    fun dueTasks(limit: Int = 30): List<OutboundTask> =
        queueTasks().filter { it.status == "pending" && it.nextAttemptAt <= System.currentTimeMillis() }
            .sortedBy { it.createdAt }.take(limit)

    fun mediaDir(): File = File(dir, "media").apply { mkdirs() }
}
