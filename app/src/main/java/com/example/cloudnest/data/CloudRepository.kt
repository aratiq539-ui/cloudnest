package com.example.cloudnest.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.cloudnest.net.StorageBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipFile

class EmptyFileException : IOException("File is empty")

class CloudRepository(
    private val context: Context,
    private val db: CloudDb,
    private val api: StorageBackend,
    private val settings: Settings,
) {

    private data class Meta(val name: String, val size: Long, val mime: String, val modifiedAt: Long)

    private fun metaOf(source: UploadSource): Meta = when (source) {
        is UploadSource.Local -> {
            val f = source.file
            Meta(f.name, f.length(), guessMime(f.name), f.lastModified())
        }

        is UploadSource.Content -> {
            var name = "file"
            var size = -1L
            context.contentResolver.query(
                source.uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val nameCol = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeCol = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameCol >= 0) c.getString(nameCol)?.let { name = it }
                    if (sizeCol >= 0 && !c.isNull(sizeCol)) size = c.getLong(sizeCol)
                }
            }
            val mime = context.contentResolver.getType(source.uri) ?: guessMime(name)
            Meta(name, size, mime, System.currentTimeMillis())
        }
    }

    private fun open(source: UploadSource): InputStream = when (source) {
        is UploadSource.Local -> source.file.inputStream()
        is UploadSource.Content ->
            context.contentResolver.openInputStream(source.uri) ?: throw IOException("Cannot open the file")
    }

    /**
     * Uploads one file. Files larger than the backend's part size are split. Every part is size-checked
     * against Telegram's reply before the file becomes visible in the index. If anything fails, the
     * parts that were already sent are removed again and nothing is added to the index.
     */
    suspend fun upload(
        source: UploadSource,
        folderId: String,
        onProgress: (name: String, done: Long, total: Long) -> Unit,
    ): CloudFile = withContext(Dispatchers.IO) {
        val meta = metaOf(source)
        val category = Category.of(meta.name, meta.mime)
        val id = UUID.randomUUID().toString()
        val chunkSize = api.chunkSize
        val sent = ArrayList<Chunk>()
        val tmp = File(context.cacheDir, "upload-$id.part")
        val thumbFile = File(context.cacheDir, "thumb-$id.jpg")
        var total = 0L
        var thumbId = ""
        try {
            val hasThumb = category in THUMB_CATEGORIES &&
                Thumbnailer.create(context, source, meta.name, meta.mime, thumbFile)
            if (source is UploadSource.Local && meta.size in 1..chunkSize) {
                // One part: send the original file directly, no temporary copy.
                val reply = api.sendDocument(
                    source.file, meta.name, "cloudnest:$id:0", if (hasThumb) thumbFile else null,
                ) { bytes -> onProgress(meta.name, bytes, meta.size) }
                if (reply.size != meta.size) throw IOException("Upload verification failed for ${meta.name}")
                thumbId = reply.thumbId
                sent.add(Chunk(id, 0, reply.messageId, reply.tgFileId, meta.size))
                total = meta.size
            } else {
                open(source).use { stream ->
                    val buffer = ByteArray(64 * 1024)
                    var index = 0
                    while (true) {
                        var read = 0L
                        tmp.outputStream().use { out ->
                            while (read < chunkSize) {
                                val want = minOf(buffer.size.toLong(), chunkSize - read).toInt()
                                val n = stream.read(buffer, 0, want)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                read += n
                            }
                        }
                        if (read == 0L) {
                            if (index == 0) throw EmptyFileException()
                            break
                        }
                        val partName =
                            if (index == 0 && read < chunkSize) meta.name else "${meta.name}.part%03d".format(index + 1)
                        val offset = total
                        val reply = api.sendDocument(
                            tmp, partName, "cloudnest:$id:$index", if (index == 0 && hasThumb) thumbFile else null,
                        ) { bytes -> onProgress(meta.name, offset + bytes, meta.size) }
                        if (reply.size != read) throw IOException("Upload verification failed for $partName")
                        if (index == 0) thumbId = reply.thumbId
                        sent.add(Chunk(id, index, reply.messageId, reply.tgFileId, read))
                        total += read
                        index++
                        if (read < chunkSize) break
                    }
                }
            }
            if (source is UploadSource.Local &&
                (source.file.length() != total || source.file.lastModified() != meta.modifiedAt)
            ) {
                throw IOException("The file changed while it was being uploaded")
            }
            val file = CloudFile(
                id = id,
                folderId = folderId,
                name = meta.name,
                mime = meta.mime,
                size = total,
                createdAt = System.currentTimeMillis(),
                chunkCount = sent.size,
                thumbId = thumbId,
                category = category,
                modifiedAt = meta.modifiedAt,
            )
            db.insertFile(file, sent)
            file
        } catch (e: Throwable) {
            withContext(NonCancellable) { sent.forEach { api.deleteMessage(it.messageId) } }
            throw e
        } finally {
            tmp.delete()
            thumbFile.delete()
        }
    }

    /**
     * Sends many small files as one zip document, which is far faster than one message per file.
     * Returns the new files in the same order as [items].
     */
    suspend fun uploadBundle(items: List<BundleItem>): List<CloudFile> = withContext(Dispatchers.IO) {
        val bundleId = UUID.randomUUID().toString()
        val zip = File(context.cacheDir, "bundle-$bundleId.zip")
        var messageId = 0L
        try {
            val hasThumb = Bundler.build(context, items.map { it.input }, zip)
            if (zip.length() > api.chunkSize) throw IOException("The bundle is too large")
            val reply = api.sendDocument(
                zip, "cloudnest-bundle-${System.currentTimeMillis()}.zip", "cloudnest:bundle:$bundleId", null,
            ) { }
            messageId = reply.messageId
            if (reply.size != zip.length()) throw IOException("Upload verification failed for the bundle")
            val now = System.currentTimeMillis()
            val files = items.mapIndexed { i, item ->
                val input = item.input
                CloudFile(
                    id = UUID.randomUUID().toString(),
                    folderId = item.folderId,
                    name = input.name,
                    mime = input.mime,
                    size = input.size,
                    createdAt = now,
                    chunkCount = 1,
                    thumbId = if (hasThumb[i]) "bundle:${reply.tgFileId}:$i" else "",
                    category = input.category,
                    modifiedAt = input.mtime,
                    bundleEntry = "f/$i",
                )
            }
            db.insertFiles(files, files.map { Chunk(it.id, 0, reply.messageId, reply.tgFileId, zip.length()) })
            files
        } catch (e: Throwable) {
            if (messageId != 0L) withContext(NonCancellable) { api.deleteMessage(messageId) }
            throw e
        } finally {
            zip.delete()
        }
    }

    /** Downloads the bundle that holds [file] and streams just that file's entry into [out]. */
    private suspend fun fetchBundleEntry(file: CloudFile, chunk: Chunk, out: OutputStream, onProgress: (Long) -> Unit) {
        val zipFile = File(context.cacheDir, "bundle-dl-${file.id}.zip")
        try {
            api.downloadToFile(chunk.tgFileId, zipFile) { got -> onProgress(minOf(got, file.size)) }
            ZipFile(zipFile).use { zip ->
                val entry = zip.getEntry(file.bundleEntry) ?: throw IOException("The file is missing from its bundle")
                val copied = zip.getInputStream(entry).use { it.copyTo(out) }
                if (copied != file.size) throw IOException("The file in the bundle has the wrong size")
            }
        } finally {
            zipFile.delete()
        }
    }

    /** Re-assembles a file from its parts and saves it to Downloads/CloudNest. */
    suspend fun download(
        file: CloudFile,
        onProgress: (done: Long, total: Long) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        val chunks = db.chunks(file.id)
        if (chunks.isEmpty() || chunks.size != file.chunkCount) {
            throw IOException("The index entry for ${file.name} is incomplete")
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE, file.mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/CloudNest")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val target = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Cannot create the download file")
        val tmp = File(context.cacheDir, "download-${file.id}.part")
        try {
            var written = 0L
            val output = resolver.openOutputStream(target) ?: throw IOException("Cannot open the download file")
            output.use { out ->
                if (file.bundleEntry.isNotEmpty()) {
                    fetchBundleEntry(file, chunks.first(), out) { got -> onProgress(got, file.size) }
                    written = file.size
                } else {
                    for (chunk in chunks) {
                        val base = written
                        api.downloadToFile(chunk.tgFileId, tmp) { got -> onProgress(base + got, file.size) }
                        if (tmp.length() != chunk.size) throw IOException("Part ${chunk.index + 1} has the wrong size")
                        tmp.inputStream().use { it.copyTo(out) }
                        written += chunk.size
                    }
                }
            }
            if (written != file.size) throw IOException("Downloaded size does not match")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(target, values, null, null)
            target
        } catch (e: Throwable) {
            resolver.delete(target, null, null)
            throw e
        } finally {
            tmp.delete()
        }
    }

    /** Downloads a file into the app's private cache so it can be viewed without saving it on the phone. */
    suspend fun preview(file: CloudFile, onProgress: (done: Long) -> Unit): File = withContext(Dispatchers.IO) {
        val chunks = db.chunks(file.id)
        if (chunks.isEmpty() || chunks.size != file.chunkCount) {
            throw IOException("The index entry for ${file.name} is incomplete")
        }
        val dir = File(context.cacheDir, "previews").apply { mkdirs() }
        val safeName = file.name.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(80)
        val target = File(dir, "${file.id}-$safeName")
        if (target.exists() && target.length() == file.size) {
            target.setLastModified(System.currentTimeMillis())
            return@withContext target
        }
        val partial = File(dir, "${file.id}.partial")
        val piece = File(dir, "${file.id}.piece")
        try {
            var written = 0L
            partial.outputStream().use { out ->
                if (file.bundleEntry.isNotEmpty()) {
                    fetchBundleEntry(file, chunks.first(), out) { got -> onProgress(got) }
                    written = file.size
                } else {
                    for (chunk in chunks) {
                        val base = written
                        api.downloadToFile(chunk.tgFileId, piece) { got -> onProgress(base + got) }
                        if (piece.length() != chunk.size) throw IOException("Part ${chunk.index + 1} has the wrong size")
                        piece.inputStream().use { it.copyTo(out) }
                        written += chunk.size
                    }
                }
            }
            if (written != file.size) throw IOException("Downloaded size does not match")
            target.delete()
            if (!partial.renameTo(target)) throw IOException("Cannot store the preview")
            target
        } finally {
            piece.delete()
            partial.delete()
        }
    }

    /** Removes the Telegram messages nobody refers to any more. Returns how many could not be removed. */
    private suspend fun purge(chunks: List<Chunk>): Int {
        var failed = 0
        chunks.distinctBy { it.messageId }.forEach { chunk ->
            if (db.chunkRefs(chunk.tgFileId) == 0 && !api.deleteMessage(chunk.messageId)) failed++
        }
        return failed
    }

    suspend fun deleteFile(file: CloudFile): Int = withContext(Dispatchers.IO) {
        val chunks = db.chunks(file.id)
        db.deleteFile(file.id)
        purge(chunks)
    }

    suspend fun deleteFolder(folderId: String): Int = withContext(Dispatchers.IO) {
        val chunks = db.filesInTree(folderId).flatMap { db.chunks(it.id) }
        db.deleteFolderTree(folderId)
        purge(chunks)
    }

    /** Saves the whole index (compressed) as a pinned document so it can be restored on another phone. */
    suspend fun backupIndex() = withContext(Dispatchers.IO) {
        val tmp = File(context.cacheDir, "cloudnest-index.json.gz")
        try {
            GZIPOutputStream(tmp.outputStream()).use { it.write(db.exportJson().toString().toByteArray()) }
            if (tmp.length() > api.chunkSize) throw IOException("The file list is too large to save")
            val sent = api.sendDocument(tmp, "cloudnest-index.json.gz", "cloudnest:index", null) { }
            api.pinMessage(sent.messageId)
            val previous = settings.indexMessageId
            settings.indexMessageId = sent.messageId
            if (previous != 0L && previous != sent.messageId) api.deleteMessage(previous)
        } finally {
            tmp.delete()
        }
    }

    /** Returns the number of restored files. */
    suspend fun restoreIndex(): Int = withContext(Dispatchers.IO) {
        val fileId = api.pinnedDocumentFileId() ?: throw IOException("No pinned index found in this chat")
        val tmp = File(context.cacheDir, "cloudnest-index-restore.bin")
        try {
            api.downloadToFile(fileId, tmp) { }
            val bytes = tmp.readBytes()
            val gzipped = bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
            val text = if (gzipped) {
                GZIPInputStream(bytes.inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }
            } else {
                bytes.toString(Charsets.UTF_8)
            }
            db.importJson(JSONObject(text))
        } finally {
            tmp.delete()
        }
    }

    private companion object {
        val THUMB_CATEGORIES = setOf(Category.PHOTO, Category.VIDEO, Category.APP)
    }
}
