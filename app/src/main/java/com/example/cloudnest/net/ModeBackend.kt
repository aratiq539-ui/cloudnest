package com.example.cloudnest.net

import com.example.cloudnest.data.Settings
import java.io.File

/** Forwards every call to the bot backend or the personal-account backend, depending on the saved mode. */
class ModeBackend(
    private val settings: Settings,
    private val bot: TelegramApi,
    private val user: TdlibBackend,
) : StorageBackend {

    private val current: StorageBackend
        get() = if (settings.isUserMode) user else bot

    override val chunkSize: Long
        get() = current.chunkSize

    override val bundleBytes: Long
        get() = current.bundleBytes

    override suspend fun sendDocument(
        file: File,
        fileName: String,
        caption: String,
        thumbnail: File?,
        onBytes: (Long) -> Unit,
    ): Sent = current.sendDocument(file, fileName, caption, thumbnail, onBytes)

    override suspend fun downloadToFile(tgFileId: String, dest: File, onBytes: (Long) -> Unit) =
        current.downloadToFile(tgFileId, dest, onBytes)

    override suspend fun deleteMessage(messageId: Long): Boolean = current.deleteMessage(messageId)

    override suspend fun pinMessage(messageId: Long) = current.pinMessage(messageId)

    override suspend fun pinnedDocumentFileId(): String? = current.pinnedDocumentFileId()

    override suspend fun verifyRemote(tgFileId: String, expectedSize: Long): Boolean =
        current.verifyRemote(tgFileId, expectedSize)

    override suspend fun describe(): String = current.describe()
}
