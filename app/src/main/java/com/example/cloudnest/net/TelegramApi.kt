package com.example.cloudnest.net

import com.example.cloudnest.data.ChatInfo
import com.example.cloudnest.data.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class TelegramException(message: String, val code: Int, val retryAfter: Int = 0) : IOException(message)

class TelegramApi(private val settings: Settings) : StorageBackend {

    override val chunkSize: Long = 19L * 1024 * 1024
    override val bundleBytes: Long = 18L * 1024 * 1024

    @Volatile
    private var penaltyUntil = 0L

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(10, TimeUnit.MINUTES)
        .build()

    private fun url(token: String, method: String) = "https://api.telegram.org/bot$token/$method"

    private fun exec(request: Request): JSONObject =
        client.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw TelegramException("HTTP ${resp.code}", resp.code)
            }
            if (!json.optBoolean("ok")) {
                throw TelegramException(
                    json.optString("description", "Telegram error"),
                    json.optInt("error_code", resp.code),
                    json.optJSONObject("parameters")?.optInt("retry_after") ?: 0,
                )
            }
            json
        }

    private fun get(token: String, method: String, vararg params: Pair<String, String>): JSONObject {
        val builder = url(token, method).toHttpUrl().newBuilder()
        params.forEach { builder.addQueryParameter(it.first, it.second) }
        return exec(Request.Builder().url(builder.build()).build())
    }

    private fun postForm(token: String, method: String, vararg params: Pair<String, String>): JSONObject {
        val form = FormBody.Builder()
        params.forEach { form.add(it.first, it.second) }
        return exec(Request.Builder().url(url(token, method)).post(form.build()).build())
    }

    private suspend fun <T> retrying(block: () -> T): T = withContext(Dispatchers.IO) {
        var attempt = 0
        var last: Exception? = null
        while (attempt < MAX_ATTEMPTS) {
            try {
                return@withContext block()
            } catch (e: TelegramException) {
                val retriable = e.code == 429 || e.code >= 500
                if (!retriable) throw e
                last = e
                attempt++
                if (e.code == 429) penaltyUntil = System.currentTimeMillis() + e.retryAfter * 1000L
                delay(maxOf(e.retryAfter, attempt * 2) * 1000L)
            } catch (e: IOException) {
                last = e
                attempt++
                delay(attempt * 2000L)
            }
        }
        throw last ?: IOException("Request failed")
    }

    // ---------- connection setup ----------

    suspend fun getMe(token: String): String = retrying {
        get(token, "getMe").getJSONObject("result").optString("username")
    }

    suspend fun chatTitle(token: String, chatId: String): String = retrying {
        val r = get(token, "getChat", "chat_id" to chatId).getJSONObject("result")
        r.optString("title").ifBlank { r.optString("first_name") }
    }

    suspend fun testPost(token: String, chatId: String, text: String) {
        retrying {
            postForm(token, "sendMessage", "chat_id" to chatId, "text" to text, "disable_notification" to "true")
        }
    }

    suspend fun detectChats(token: String): List<ChatInfo> = retrying {
        val updates = get(token, "getUpdates", "limit" to "100").getJSONArray("result")
        val found = LinkedHashMap<String, String>()
        val keys = listOf("channel_post", "edited_channel_post", "message", "my_chat_member")
        for (i in 0 until updates.length()) {
            val update = updates.getJSONObject(i)
            for (key in keys) {
                val chat = update.optJSONObject(key)?.optJSONObject("chat") ?: continue
                val title = chat.optString("title").ifBlank { chat.optString("first_name") }
                found[chat.get("id").toString()] = title
            }
        }
        found.map { ChatInfo(it.key, it.value) }
    }

    // ---------- storage operations ----------

    private val sendGate = Mutex()
    private var lastSendAt = 0L

    /** Telegram allows roughly 20 messages per minute into one chat, so uploads are spaced out. */
    private suspend fun pace() {
        sendGate.withLock {
            val wait = maxOf(lastSendAt + MIN_SEND_GAP_MS, penaltyUntil) - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            lastSendAt = System.currentTimeMillis()
        }
    }

    override suspend fun sendDocument(
        file: File,
        fileName: String,
        caption: String,
        thumbnail: File?,
        onBytes: (Long) -> Unit,
    ): Sent {
        pace()
        return retrying {
            val builder = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", settings.chatId)
                .addFormDataPart("caption", caption)
                .addFormDataPart("disable_notification", "true")
            if (thumbnail != null && thumbnail.length() > 0L) {
                builder.addFormDataPart("thumbnail", "thumb.jpg", thumbnail.asRequestBody("image/jpeg".toMediaType()))
            }
            builder.addFormDataPart("document", fileName, ProgressBody(file, onBytes))
            val json = exec(
                Request.Builder().url(url(settings.botToken, "sendDocument")).post(builder.build()).build()
            )
            val result = json.getJSONObject("result")
            val doc = result.getJSONObject("document")
            val thumb = doc.optJSONObject("thumbnail") ?: doc.optJSONObject("thumb")
            Sent(
                result.getLong("message_id"),
                doc.getString("file_id"),
                doc.optLong("file_size", file.length()),
                thumb?.optString("file_id").orEmpty(),
            )
        }
    }

    override suspend fun downloadToFile(tgFileId: String, dest: File, onBytes: (Long) -> Unit) {
        val path = retrying {
            get(settings.botToken, "getFile", "file_id" to tgFileId)
                .getJSONObject("result").getString("file_path")
        }
        retrying {
            val request = Request.Builder()
                .url("https://api.telegram.org/file/bot${settings.botToken}/$path")
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw TelegramException("HTTP ${resp.code}", resp.code)
                val body = resp.body ?: throw IOException("Empty response body")
                dest.outputStream().use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            total += n
                            onBytes(total)
                        }
                    }
                }
            }
        }
    }

    override suspend fun deleteMessage(messageId: Long): Boolean =
        try {
            retrying {
                postForm(
                    settings.botToken, "deleteMessage",
                    "chat_id" to settings.chatId, "message_id" to messageId.toString(),
                )
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }

    override suspend fun pinMessage(messageId: Long) {
        retrying {
            postForm(
                settings.botToken, "pinChatMessage",
                "chat_id" to settings.chatId,
                "message_id" to messageId.toString(),
                "disable_notification" to "true",
            )
        }
    }

    override suspend fun pinnedDocumentFileId(): String? = retrying {
        val chat = get(settings.botToken, "getChat", "chat_id" to settings.chatId).getJSONObject("result")
        chat.optJSONObject("pinned_message")?.optJSONObject("document")?.optString("file_id")
            ?.takeIf { it.isNotBlank() }
    }

    override suspend fun verifyRemote(tgFileId: String, expectedSize: Long): Boolean =
        try {
            val result = retrying {
                get(settings.botToken, "getFile", "file_id" to tgFileId).getJSONObject("result")
            }
            result.has("file_size") && result.getLong("file_size") == expectedSize
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }

    override suspend fun describe(): String {
        val bot = getMe(settings.botToken)
        val title = chatTitle(settings.botToken, settings.chatId)
        return "@$bot, $title"
    }

    private class ProgressBody(
        private val file: File,
        private val onBytes: (Long) -> Unit,
    ) : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()

        override fun contentLength() = file.length()

        override fun writeTo(sink: BufferedSink) {
            file.source().use { source ->
                var total = 0L
                var reported = 0L
                while (true) {
                    val read = source.read(sink.buffer, 64 * 1024L)
                    if (read == -1L) break
                    total += read
                    sink.emitCompleteSegments()
                    if (total - reported >= 256 * 1024L) {
                        reported = total
                        onBytes(total)
                    }
                }
                onBytes(total)
            }
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
        const val MIN_SEND_GAP_MS = 2_000L
    }
}
