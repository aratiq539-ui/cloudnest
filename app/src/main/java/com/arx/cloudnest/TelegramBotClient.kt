package com.arx.cloudnest

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

data class TgUser(val id: Long, val firstName: String, val lastName: String = "", val username: String = "") {
    val displayName: String get() = listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ")
}
data class TgChat(val id: Long, val type: String, val title: String = "", val username: String = "")
data class TgMessage(
    val messageId: Long, val chat: TgChat, val from: TgUser? = null,
    val date: Long = 0L, val text: String = "", val caption: String = "",
    val voiceFileId: String = "", val audioFileId: String = "", val documentFileId: String = "",
    val photoFileId: String = ""
)
data class TgFile(val fileId: String, val fileUniqueId: String = "", val fileSize: Long = 0L, val filePath: String = "")
data class TgUpdate(val updateId: Long, val message: TgMessage? = null)

/**
 * Minimal Telegram Bot API client (https://core.telegram.org/bots/api).
 * A bot can message users who have started it; it cannot read a personal
 * account's Saved Messages directly. See README_BN.md for the distinction
 * between Bot API and a personal-account (TDLib/MTProto) login.
 */
class TelegramBotClient(private val token: String) {
    private val base = "https://api.telegram.org/bot$token"
    private val fileBase = "https://api.telegram.org/file/bot$token"

    fun getMe(): TgUser {
        val r = call("getMe")
        return parseUser(r)
    }

    fun getUpdates(offset: Long, timeoutSec: Int = 0): List<TgUpdate> {
        val r = call("getUpdates", mapOf("offset" to offset.toString(), "timeout" to timeoutSec.toString(), "limit" to "50"))
        val arr = r.optJSONArray("result") ?: JSONArray()
        val out = mutableListOf<TgUpdate>()
        for (i in 0 until arr.length()) {
            val u = arr.getJSONObject(i)
            val msgJson = u.optJSONObject("message") ?: u.optJSONObject("edited_message")
            out.add(TgUpdate(u.optLong("update_id"), msgJson?.let { parseMessage(it) }))
        }
        return out
    }

    fun sendMessage(chatId: Long, text: String, replyToMessageId: Long? = null, customEmojiId: String = "") {
        val params = mutableMapOf("chat_id" to chatId.toString(), "text" to text.take(4000))
        if (replyToMessageId != null && replyToMessageId > 0) params["reply_to_message_id"] = replyToMessageId.toString()
        if (customEmojiId.isNotBlank()) {
            // Premium custom emoji: attach entity to the first emoji-ish char if possible.
            // Falls back to plain text if Telegram rejects it.
            try {
                params["entities"] = JSONArray().put(JSONObject()
                    .put("type", "custom_emoji").put("offset", 0).put("length", 1)
                    .put("custom_emoji_id", customEmojiId)).toString()
                call("sendMessage", params)
                return
            } catch (_: Exception) { /* fall through to plain */ }
            params.remove("entities")
        }
        call("sendMessage", params)
    }

    fun editMessageText(chatId: Long, messageId: Long, text: String) {
        call("editMessageText", mapOf("chat_id" to chatId.toString(), "message_id" to messageId.toString(), "text" to text.take(4000)))
    }

    fun deleteMessage(chatId: Long, messageId: Long) {
        runCatching { call("deleteMessage", mapOf("chat_id" to chatId.toString(), "message_id" to messageId.toString())) }
    }

    fun getChat(chatId: Long): TgChat {
        val r = call("getChat", mapOf("chat_id" to chatId.toString()))
        return parseChat(r.getJSONObject("result"))
    }

    fun getFile(fileId: String): TgFile {
        val r = call("getFile", mapOf("file_id" to fileId))
        val f = r.getJSONObject("result")
        return TgFile(f.optString("file_id"), f.optString("file_unique_id"), f.optLong("file_size"), f.optString("file_path"))
    }

    fun sendDocument(chatId: Long, file: File, caption: String = "", onProgress: ((Long, Long) -> Unit)? = null): JSONObject {
        val parts = mutableMapOf<String, String>("chat_id" to chatId.toString(), "caption" to caption.take(1000))
        val result = multipart("sendDocument", parts, "document", file.name, file, onProgress)
        return result.optJSONObject("result") ?: JSONObject()
    }

    fun sendVoice(chatId: Long, file: File, caption: String = ""): JSONObject {
        val parts = mutableMapOf<String, String>("chat_id" to chatId.toString(), "caption" to caption.take(1000))
        val result = multipart("sendVoice", parts, "voice", file.name, file, null)
        return result.optJSONObject("result") ?: JSONObject()
    }

    fun sendAudio(chatId: Long, file: File, caption: String = ""): JSONObject {
        val parts = mutableMapOf<String, String>("chat_id" to chatId.toString(), "caption" to caption.take(1000))
        val result = multipart("sendAudio", parts, "audio", file.name, file, null)
        return result.optJSONObject("result") ?: JSONObject()
    }

    fun downloadToFile(fileId: String, dest: File) {
        val info = getFile(fileId)
        val conn = (URL("$fileBase/${info.filePath}").openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 120_000; requestMethod = "GET"
        }
        if (conn.responseCode !in 200..299) throw IllegalStateException("Download failed HTTP ${conn.responseCode}")
        conn.inputStream.use { input -> dest.outputStream().use { input.copyTo(it) } }
    }

    fun downloadToStream(fileId: String, output: OutputStream) {
        val info = getFile(fileId)
        val conn = (URL("$fileBase/${info.filePath}").openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 120_000; requestMethod = "GET"
        }
        if (conn.responseCode !in 200..299) throw IllegalStateException("Download failed HTTP ${conn.responseCode}")
        conn.inputStream.use { it.copyTo(output) }
    }

    private fun call(method: String, params: Map<String, String> = emptyMap()): JSONObject {
        val qs = params.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        val url = if (qs.isBlank()) URL("$base/$method") else URL("$base/$method?$qs")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 90_000; requestMethod = "GET"
        }
        val body = try { conn.inputStream.bufferedReader().readText() }
            catch (e: Exception) { conn.errorStream?.bufferedReader()?.readText() ?: throw e }
        val json = JSONObject(body)
        if (!json.optBoolean("ok")) throw IllegalStateException("Telegram: ${json.optString("description", "error")}")
        return json
    }

    private fun multipart(method: String, fields: Map<String, String>, fileField: String, fileName: String, file: File, onProgress: ((Long, Long) -> Unit)?): JSONObject {
        val boundary = "----CloudNest" + UUID.randomUUID().toString().replace("-", "")
        val conn = (URL("$base/$method").openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 600_000; requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        val total = file.length()
        conn.outputStream.use { out ->
            val w = out
            for ((k, v) in fields) {
                w.write("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n".toByteArray(Charsets.UTF_8))
            }
            w.write("--$boundary\r\nContent-Disposition: form-data; name=\"$fileField\"; filename=\"${fileName.replace("\"", "")}\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024); var sent = 0L; var n: Int
                while (input.read(buf).also { n = it } != -1) { w.write(buf, 0, n); sent += n; onProgress?.invoke(sent, total) }
            }
            w.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
            w.flush()
        }
        val body = try { conn.inputStream.bufferedReader().readText() }
            catch (e: Exception) { conn.errorStream?.bufferedReader()?.readText() ?: throw e }
        val json = JSONObject(body)
        if (!json.optBoolean("ok")) throw IllegalStateException("Telegram upload: ${json.optString("description", "error")}")
        return json
    }

    private fun enc(s: String): String = URLEncoder.encode(s, Charsets.UTF_8.name())
    private fun parseUser(o: JSONObject) = TgUser(o.optLong("id"), o.optString("first_name"), o.optString("last_name"), o.optString("username"))
    private fun parseChat(o: JSONObject) = TgChat(o.optLong("id"), o.optString("type"), o.optString("title"), o.optString("username"))
    private fun parseMessage(o: JSONObject): TgMessage {
        val chat = o.optJSONObject("chat")?.let { parseChat(it) } ?: TgChat(0, "")
        val from = o.optJSONObject("from")?.let { parseUser(it) }
        val voice = o.optJSONObject("voice")?.optString("file_id").orEmpty()
        val audio = o.optJSONObject("audio")?.optString("file_id").orEmpty()
        val doc = o.optJSONObject("document")?.optString("file_id").orEmpty()
        var photo = ""
        o.optJSONArray("photo")?.let { arr -> if (arr.length() > 0) photo = arr.getJSONObject(arr.length() - 1).optString("file_id") }
        return TgMessage(o.optLong("message_id"), chat, from, o.optLong("date"), o.optString("text"), o.optString("caption"), voice, audio, doc, photo)
    }
}
