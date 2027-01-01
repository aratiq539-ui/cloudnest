package com.arx.cloudnest

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * Uploads selected files to Telegram through the Bot API (the configured
 * cloud chat — use your own chat with the bot, or a private channel/group
 * where the bot is admin). Each upload is:
 *  1. hashed (SHA-256) locally,
 *  2. copied to a temp file and sent with sendDocument (progress reported),
 *  3. verified by re-reading the returned message/file_id and checking size,
 *  4. recorded in the local manifest + a manifest JSON is sent to the same chat,
 *  5. only then, if enabled, the local original is deleted via SAF.
 * Files are never deleted before verification succeeds.
 */
class CloudBackupEngine(private val context: Context) {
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
        client: TelegramBotClient, chatId: Long, uri: Uri, displayName: String,
        category: String, onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): CloudManifestEntry {
        val sha = sha256Of(uri)
        val size = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        val tmpDir = File(context.cacheDir, "cloud_upload").apply { mkdirs() }
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "file" }
        val tmp = File(tmpDir, "${UUID.randomUUID()}_$safeName")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                ?: error("Cannot read $displayName")
            // Verify local copy hash before sending.
            val localHash = sha256File(tmp)
            check(localHash == sha) { "Local copy hash mismatch for $displayName" }

            val caption = "CloudNest cloud backup\nName: $displayName\nCategory: $category\nSHA256: $sha\nUploaded: ${java.util.Date()}"
            val result = client.sendDocument(chatId, tmp, caption, onProgress)
            val msgId = result.optLong("message_id")
            val doc = result.optJSONObject("document")
            val fileId = doc?.optString("file_id").orEmpty()
            val remoteSize = doc?.optLong("file_size", -1L) ?: -1L

            // Verification: Telegram must return a message with a document
            // whose size matches the local file.
            val verified = msgId > 0 && fileId.isNotBlank() && (remoteSize < 0 || remoteSize == tmp.length())
            check(verified) { "Telegram upload verification failed for $displayName" }

            val entry = CloudManifestEntry(
                id = UUID.randomUUID().toString(), originalName = displayName, size = tmp.length(),
                sha256 = sha, chatId = chatId, telegramMessageId = msgId, fileId = fileId,
                uploadedAt = System.currentTimeMillis(), sourceUri = uri.toString(),
                deletedLocal = false, verified = true
            )
            crm.addManifest(entry)
            sendManifestCopy(client, chatId, entry)
            return entry
        } finally {
            tmp.delete()
        }
    }

    private fun sendManifestCopy(client: TelegramBotClient, chatId: Long, e: CloudManifestEntry) {
        runCatching {
            val json = JSONObject().put("app", "CloudNest").put("version", BuildConfig.VERSION_NAME)
                .put("id", e.id).put("originalName", e.originalName).put("size", e.size).put("sha256", e.sha256)
                .put("telegramMessageId", e.telegramMessageId).put("fileId", e.fileId)
                .put("uploadedAt", e.uploadedAt).put("verified", e.verified).toString(2)
            val f = File(context.cacheDir, "cloudnest_manifest_${e.id.take(8)}.json")
            f.writeText(json)
            try { client.sendDocument(chatId, f, "CloudNest manifest: ${e.originalName}") } finally { f.delete() }
        }
    }

    /** Delete the SAF original. Returns true only if it really was deleted. */
    fun deleteOriginal(uri: Uri): Boolean {
        return runCatching {
            val docId = DocumentsContract.getDocumentId(uri)
            DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(uri, docId))
        }.getOrDefault(false)
    }

    fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024); var n: Int
            while (input.read(buf).also { n = it } != -1) digest.update(buf, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun manifestText(): String {
        val list = crm.manifest().sortedByDescending { it.uploadedAt }
        if (list.isEmpty()) return "No cloud backups yet. Connect Telegram (Bot API) and upload selected files."
        return list.joinToString("\n\n") { e ->
            "• ${e.originalName}\n  ${formatBytes(e.size)} · verified=${e.verified} · localDeleted=${e.deletedLocal}\n" +
                "  msgId=${e.telegramMessageId} · ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(e.uploadedAt))}\n" +
                "  sha256=${e.sha256.take(16)}…"
        }
    }

    private fun formatBytes(b: Long): String {
        if (b < 0) return "Unknown"
        val units = arrayOf("B", "KB", "MB", "GB"); var v = b.toDouble(); var i = 0
        while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
        return "${java.text.DecimalFormat("#,##0.0").format(v)} ${units[i]}"
    }
}
