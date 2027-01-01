package com.arx.cloudnest

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * Personal-account backup engine: uploads files directly to the logged-in
 * user's own Saved Messages chat through TDLib. Same safety contract as
 * the Bot engine: hash locally, upload, verify the returned message
 * (id + document size), record manifest, and only then (optionally)
 * delete the device original.
 */
class TdlibSavedMessagesEngine(private val context: Context) {
    private val crm = CrmStore(context)

    fun sha256Of(uri: Uri): String {
        val digest = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(64 * 1024); var n: Int
            while (input.read(buf).also { n = it } != -1) digest.update(buf, 0, n)
        } ?: error("Cannot read file")
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun uploadOne(
        client: TdlibClient, savedChatId: Long, uri: Uri, displayName: String, category: String
    ): CloudManifestEntry {
        val sha = sha256Of(uri)
        val tmpDir = File(context.cacheDir, "tdlib_upload").apply { mkdirs() }
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "file" }
        val tmp = File(tmpDir, "${UUID.randomUUID()}_$safeName")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                ?: error("Cannot read $displayName")
            check(sha256File(tmp) == sha) { "Local copy hash mismatch for $displayName" }

            val caption = "CloudNest · Saved Messages backup\nName: $displayName\nCategory: $category\nSHA256: $sha"
            val result = client.sendDocumentToChat(savedChatId, tmp.absolutePath, displayName, caption)
            val msgId = result.optLong("id")
            val doc = result.optJSONObject("content")?.optJSONObject("document")?.optJSONObject("document")
            val remoteSize = doc?.optLong("size", -1L) ?: -1L
            val verified = msgId > 0 && (remoteSize < 0 || remoteSize == tmp.length())
            check(verified) { "Saved Messages upload verification failed for $displayName" }

            val entry = CloudManifestEntry(
                id = UUID.randomUUID().toString(), originalName = displayName, size = tmp.length(),
                sha256 = sha, chatId = savedChatId, telegramMessageId = msgId,
                fileId = doc?.optString("id").orEmpty(), uploadedAt = System.currentTimeMillis(),
                sourceUri = uri.toString(), deletedLocal = false, verified = true
            )
            crm.addManifest(entry)
            runCatching {
                val json = JSONObject().put("app", "CloudNest").put("version", BuildConfig.VERSION_NAME)
                    .put("id", entry.id).put("originalName", displayName).put("size", entry.size)
                    .put("sha256", sha).put("telegramMessageId", msgId).put("verified", true).toString(2)
                client.sendTextToChat(savedChatId, "CloudNest manifest (Saved Messages):\n$json")
            }
            return entry
        } finally {
            tmp.delete()
        }
    }

    fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024); var n: Int
            while (input.read(buf).also { n = it } != -1) digest.update(buf, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * TDLib authorization state machine helpers.
 * States (from updateAuthorizationState): waitTdlibParameters (handled in
 * TdlibClient init), waitPhoneNumber, waitCode, waitPassword,
 * waitRegistration, ready.
 * OTP and 2-step password are entered by the user on their own device in
 * the app UI and are never logged or sent anywhere else.
 */
object TdlibAuthFlow {
    fun stateOf(update: JSONObject): String {
        val auth = update.optJSONObject("authorization_state") ?: return ""
        return auth.optString("@type")
    }

    const val WAIT_PHONE = "authorizationStateWaitPhoneNumber"
    const val WAIT_CODE = "authorizationStateWaitCode"
    const val WAIT_PASSWORD = "authorizationStateWaitPassword"
    const val WAIT_REGISTRATION = "authorizationStateWaitRegistration"
    const val READY = "authorizationStateReady"
}
