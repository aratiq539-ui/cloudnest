package com.example.cloudnest.net

import java.io.File

data class Sent(val messageId: Long, val tgFileId: String, val size: Long, val thumbId: String = "")

/** Where files are kept in Telegram: through a bot, or through the person's own account. */
interface StorageBackend {
    /** Largest single part this backend uploads. Bigger files are split. */
    val chunkSize: Long

    /** Target size of one bundle of small files. */
    val bundleBytes: Long

    suspend fun sendDocument(
        file: File,
        fileName: String,
        caption: String,
        thumbnail: File? = null,
        onBytes: (Long) -> Unit,
    ): Sent

    suspend fun downloadToFile(tgFileId: String, dest: File, onBytes: (Long) -> Unit)

    suspend fun deleteMessage(messageId: Long): Boolean

    suspend fun pinMessage(messageId: Long)

    suspend fun pinnedDocumentFileId(): String?

    /** True only when Telegram confirms the stored file exists and has exactly [expectedSize] bytes. */
    suspend fun verifyRemote(tgFileId: String, expectedSize: Long): Boolean

    /** A short human-readable line that proves the connection works. */
    suspend fun describe(): String
}
