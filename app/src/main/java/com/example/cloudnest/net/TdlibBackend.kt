package com.example.cloudnest.net

import android.content.Context
import android.os.Build
import android.util.Base64
import com.example.cloudnest.data.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

sealed interface UserAuth {
    data object Unavailable : UserAuth
    data object Idle : UserAuth
    data object Starting : UserAuth
    data object WaitPhone : UserAuth
    data class WaitCode(val phone: String) : UserAuth
    data class WaitPassword(val hint: String) : UserAuth
    data object Ready : UserAuth
    data class Failed(val message: String) : UserAuth
}

/**
 * Logs in with a phone number and a code, like the Telegram app, and keeps files in "Saved Messages".
 *
 * It talks to Telegram's TDLib, which is added as a dependency (see app/build.gradle.kts). TDLib is looked up
 * by reflection and works with both the JSON flavour (JsonClient) and the typed flavour (Client and TdApi),
 * so the app still builds and runs in bot mode if the library is missing.
 */
class TdlibBackend(
    private val context: Context,
    private val settings: Settings,
) : StorageBackend {

    override val chunkSize: Long = 1_900L * 1024 * 1024
    override val bundleBytes: Long = 64L * 1024 * 1024

    private val transport: TdTransport? = JsonTransport.create() ?: TypedTransport.create()

    val isAvailable: Boolean get() = transport != null

    /** Empty when TDLib loaded, otherwise the reasons it could not be loaded. */
    val problem: String get() = if (transport != null) "" else TdDiagnostics.message

    private val _auth = MutableStateFlow<UserAuth>(if (transport == null) UserAuth.Unavailable else UserAuth.Idle)
    val auth: StateFlow<UserAuth> = _auth.asStateFlow()

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendResults = ConcurrentHashMap<Long, CompletableDeferred<JSONObject>>()
    private val fileListeners = ConcurrentHashMap<Int, (Long) -> Unit>()
    private val sendGate = Mutex()

    @Volatile private var running = false

    @Volatile private var awaitingParameters = false

    @Volatile private var savedChatId = 0L

    private var lastSendAt = 0L

    // ---------- lifecycle ----------

    @Synchronized
    fun start() {
        val t = transport ?: return
        if (running) return
        running = true
        _auth.value = UserAuth.Starting
        t.start { update -> handle(update) }
    }

    /** Saves the API credentials and starts (or resumes) the login. */
    fun begin(apiId: Int, apiHash: String) {
        settings.apiId = apiId
        settings.apiHash = apiHash
        if (running && awaitingParameters) sendParameters() else start()
    }

    suspend fun submitPhone(phone: String) {
        request(JSONObject().put("@type", "setAuthenticationPhoneNumber").put("phone_number", phone.trim()))
    }

    suspend fun submitCode(code: String) {
        request(JSONObject().put("@type", "checkAuthenticationCode").put("code", code.trim()))
    }

    suspend fun submitPassword(password: String) {
        request(JSONObject().put("@type", "checkAuthenticationPassword").put("password", password))
    }

    suspend fun logout() {
        if (transport == null) return
        try {
            start()
            request(JSONObject().put("@type", "logOut"), 20_000)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // the session is dropped on our side either way
        }
        settings.userLoggedIn = false
        savedChatId = 0L
    }

    // ---------- plumbing ----------

    private fun rawSend(obj: JSONObject) {
        transport?.send(obj) { }
    }

    private suspend fun request(obj: JSONObject, timeoutMs: Long = 120_000): JSONObject {
        val t = transport ?: throw IOException("TDLib is not installed")
        val deferred = CompletableDeferred<JSONObject>()
        t.send(obj) { deferred.complete(it) }
        val result = try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            throw IOException("Telegram did not answer in time")
        }
        if (result.optString("@type") == "error") {
            throw TelegramException(result.optString("message", "Telegram error"), result.optInt("code", 0))
        }
        return result
    }

    private fun sendDeferred(oldId: Long): CompletableDeferred<JSONObject> =
        sendResults.getOrPut(oldId) { CompletableDeferred() }

    private fun handle(obj: JSONObject) {
        when (obj.optString("@type")) {
            "updateAuthorizationState" -> onAuthorizationState(obj.getJSONObject("authorization_state"))
            "updateFile" -> {
                val file = obj.getJSONObject("file")
                val uploaded = file.optJSONObject("remote")?.optLong("uploaded_size") ?: 0L
                fileListeners[file.getInt("id")]?.invoke(uploaded)
            }

            "updateMessageSendSucceeded" ->
                sendDeferred(obj.getLong("old_message_id")).complete(obj.getJSONObject("message"))

            "updateMessageSendFailed" -> {
                val error = obj.optJSONObject("error")
                val code = error?.optInt("code") ?: obj.optInt("error_code")
                val message = error?.optString("message") ?: obj.optString("error_message")
                sendDeferred(obj.getLong("old_message_id"))
                    .completeExceptionally(TelegramException(message.ifBlank { "Send failed" }, code))
            }
        }
    }

    private fun onAuthorizationState(state: JSONObject) {
        when (state.optString("@type")) {
            "authorizationStateWaitTdlibParameters" -> {
                awaitingParameters = true
                if (settings.apiId != 0 && settings.apiHash.isNotBlank()) sendParameters()
                else _auth.value = UserAuth.Idle
            }

            "authorizationStateWaitEncryptionKey" -> io.launch {
                try {
                    request(JSONObject().put("@type", "checkDatabaseEncryptionKey").put("encryption_key", databaseKey()))
                } catch (e: Exception) {
                    _auth.value = UserAuth.Failed(e.message.orEmpty())
                }
            }

            "authorizationStateWaitPhoneNumber" -> _auth.value = UserAuth.WaitPhone
            "authorizationStateWaitCode" -> _auth.value = UserAuth.WaitCode(
                state.optJSONObject("code_info")?.optString("phone_number").orEmpty()
            )

            "authorizationStateWaitPassword" -> _auth.value = UserAuth.WaitPassword(state.optString("password_hint"))
            "authorizationStateReady" -> {
                settings.userLoggedIn = true
                _auth.value = UserAuth.Ready
            }

            "authorizationStateClosed" -> {
                running = false
                transport?.stop()
                awaitingParameters = false
                _auth.value = UserAuth.Idle
            }
        }
    }

    private fun sendParameters() {
        awaitingParameters = false
        val base = File(context.filesDir, "tdlib")
        val fields = JSONObject()
            .put("use_test_dc", false)
            .put("database_directory", File(base, "db").apply { mkdirs() }.path)
            .put("files_directory", File(base, "files").apply { mkdirs() }.path)
            .put("database_encryption_key", databaseKey())
            .put("use_file_database", false)
            .put("use_chat_info_database", true)
            .put("use_message_database", false)
            .put("use_secret_chats", false)
            .put("api_id", settings.apiId)
            .put("api_hash", settings.apiHash)
            .put("system_language_code", "en")
            .put("device_model", Build.MODEL)
            .put("system_version", Build.VERSION.RELEASE)
            .put("application_version", "1.0")
        // Newer TDLib reads the fields directly, older versions read them from "parameters".
        val request = JSONObject(fields.toString())
            .put("@type", "setTdlibParameters")
            .put("parameters", JSONObject(fields.toString()).put("@type", "tdlibParameters"))
        io.launch {
            try {
                request(request)
            } catch (e: Exception) {
                awaitingParameters = true
                _auth.value = UserAuth.Failed(e.message.orEmpty())
            }
        }
    }

    private fun databaseKey(): String {
        if (settings.tdKey.isBlank()) {
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            settings.tdKey = Base64.encodeToString(bytes, Base64.NO_WRAP)
        }
        return settings.tdKey
    }

    private suspend fun ready(): Long {
        start()
        if (_auth.value != UserAuth.Ready) {
            try {
                withTimeout(60_000) {
                    _auth.first {
                        it == UserAuth.Ready || it == UserAuth.WaitPhone || it is UserAuth.WaitCode ||
                            it is UserAuth.WaitPassword || it is UserAuth.Failed || it == UserAuth.Unavailable
                    }
                }
            } catch (e: TimeoutCancellationException) {
                throw IOException("Telegram is not connected yet")
            }
            if (_auth.value != UserAuth.Ready) throw IOException("Your Telegram account is not logged in")
        }
        if (savedChatId == 0L) {
            val me = request(JSONObject().put("@type", "getMe"))
            val chat = request(
                JSONObject().put("@type", "createPrivateChat").put("user_id", me.getLong("id")).put("force", false)
            )
            savedChatId = chat.getLong("id")
        }
        return savedChatId
    }

    private fun localFile(file: File): JSONObject =
        JSONObject().put("@type", "inputFileLocal").put("path", file.absolutePath)

    // ---------- StorageBackend ----------

    override suspend fun sendDocument(
        file: File,
        fileName: String,
        caption: String,
        thumbnail: File?,
        onBytes: (Long) -> Unit,
    ): Sent {
        val chatId = ready()
        sendGate.withLock {
            val wait = lastSendAt + MIN_SEND_GAP_MS - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            lastSendAt = System.currentTimeMillis()
        }
        val content = JSONObject()
            .put("@type", "inputMessageDocument")
            .put("document", localFile(file))
            .put("disable_content_type_detection", true)
            .put("caption", JSONObject().put("@type", "formattedText").put("text", caption))
        if (thumbnail != null && thumbnail.length() > 0L) {
            content.put(
                "thumbnail",
                JSONObject().put("@type", "inputThumbnail").put("thumbnail", localFile(thumbnail))
                    .put("width", 320).put("height", 320),
            )
        }
        val pendingMessage = request(
            JSONObject().put("@type", "sendMessage").put("chat_id", chatId).put("input_message_content", content),
            60_000,
        )
        val oldId = pendingMessage.getLong("id")
        val localFileId = pendingMessage.getJSONObject("content").getJSONObject("document")
            .getJSONObject("document").getInt("id")
        fileListeners[localFileId] = onBytes
        val deferred = sendDeferred(oldId)
        try {
            val message = try {
                withTimeout(SEND_TIMEOUT_MS) { deferred.await() }
            } catch (e: TimeoutCancellationException) {
                throw IOException("The upload took too long")
            }
            val document = message.getJSONObject("content").getJSONObject("document")
            val remote = document.getJSONObject("document")
            return Sent(
                messageId = message.getLong("id"),
                tgFileId = remote.getJSONObject("remote").getString("id"),
                size = remote.optLong("size", file.length()),
                thumbId = document.optJSONObject("thumbnail")?.optJSONObject("file")
                    ?.optJSONObject("remote")?.optString("id").orEmpty(),
            )
        } finally {
            fileListeners.remove(localFileId)
            sendResults.remove(oldId)
        }
    }

    override suspend fun downloadToFile(tgFileId: String, dest: File, onBytes: (Long) -> Unit) {
        ready()
        val info = request(JSONObject().put("@type", "getRemoteFile").put("remote_file_id", tgFileId))
        val id = info.getInt("id")
        val done = request(
            JSONObject().put("@type", "downloadFile").put("file_id", id).put("priority", 16)
                .put("offset", 0).put("limit", 0).put("synchronous", true),
            DOWNLOAD_TIMEOUT_MS,
        )
        val local = done.getJSONObject("local")
        val path = local.optString("path")
        if (path.isBlank() || !local.optBoolean("is_downloading_completed")) {
            throw IOException("Telegram did not finish the download")
        }
        File(path).copyTo(dest, overwrite = true)
        onBytes(dest.length())
        try {
            request(JSONObject().put("@type", "deleteFile").put("file_id", id), 30_000)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // the cached copy is only a convenience
        }
    }

    override suspend fun deleteMessage(messageId: Long): Boolean =
        try {
            val chatId = ready()
            request(
                JSONObject().put("@type", "deleteMessages").put("chat_id", chatId)
                    .put("message_ids", JSONArray().put(messageId)).put("revoke", true),
                60_000,
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }

    override suspend fun pinMessage(messageId: Long) {
        val chatId = ready()
        request(
            JSONObject().put("@type", "pinChatMessage").put("chat_id", chatId).put("message_id", messageId)
                .put("disable_notification", true).put("only_for_self", false)
        )
    }

    override suspend fun pinnedDocumentFileId(): String? {
        val chatId = ready()
        return try {
            val message = request(JSONObject().put("@type", "getChatPinnedMessage").put("chat_id", chatId))
            message.optJSONObject("content")?.optJSONObject("document")?.optJSONObject("document")
                ?.optJSONObject("remote")?.optString("id")?.takeIf { it.isNotBlank() }
        } catch (e: TelegramException) {
            null
        }
    }

    override suspend fun verifyRemote(tgFileId: String, expectedSize: Long): Boolean =
        try {
            ready()
            val info = request(JSONObject().put("@type", "getRemoteFile").put("remote_file_id", tgFileId))
            info.optLong("size", -1L) == expectedSize
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }

    override suspend fun describe(): String {
        ready()
        return "Saved Messages"
    }

    private companion object {
        const val MIN_SEND_GAP_MS = 500L
        const val SEND_TIMEOUT_MS = 6L * 3_600_000L
        const val DOWNLOAD_TIMEOUT_MS = 6L * 3_600_000L
    }
}
