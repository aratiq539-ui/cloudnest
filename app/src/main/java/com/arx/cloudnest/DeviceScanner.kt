package com.arx.cloudnest

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

data class ScannedFile(
    val uri: Uri,
    val name: String,
    val size: Long,
    val mime: String,
    val bucket: String,
    val dateAdded: Long
) {
    val category: String get() = when {
        mime.startsWith("image/") -> if (name.lowercase().contains("screenshot")) "Screenshots" else "Photos"
        mime.startsWith("video/") -> "Videos"
        mime.startsWith("audio/") -> "Audio"
        mime.startsWith("text/") || mime.contains("pdf") || mime.contains("document") ||
            mime.contains("spreadsheet") || mime.contains("presentation") || mime.contains("zip") -> "Documents"
        bucket.lowercase().contains("download") -> "Downloaded files"
        else -> "Documents"
    }
}

/**
 * Scans the device photo/video/audio/document library through MediaStore.
 * This is what makes backup automatic: the user no longer has to pick
 * every file by hand with the file picker. Works with normal media
 * permissions; with All Files Access it also sees Downloads/Documents
 * reliably on every OEM.
 */
class DeviceScanner(private val context: Context) {

    fun scan(limit: Int = 2000): List<ScannedFile> {
        val out = mutableListOf<ScannedFile>()
        query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/%", out, limit)
        query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video/%", out, limit)
        query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "audio/%", out, limit)
        query(MediaStore.Files.getContentUri("external"), null, out, limit)
        // De-duplicate by uri, newest first, drop zero-size / vault files.
        return out.filter { it.size > 0 && !it.name.endsWith(".cnv") }
            .distinctBy { it.uri.toString() }
            .sortedByDescending { it.dateAdded }
            .take(limit)
    }

    private fun query(collection: Uri, mimePrefix: String?, out: MutableList<ScannedFile>, limit: Int) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATE_ADDED
        )
        val bucketCol = if (collection == MediaStore.Files.getContentUri("external")) null else MediaStore.MediaColumns.BUCKET_DISPLAY_NAME
        val proj = if (bucketCol != null) projection + bucketCol else projection
        val selection: String?
        val args: Array<String>?
        if (mimePrefix != null) {
            selection = "${MediaStore.MediaColumns.MIME_TYPE} LIKE ? AND ${MediaStore.MediaColumns.SIZE} > 0"
            args = arrayOf("$mimePrefix%")
        } else {
            // Files collection: only document-like types to keep the list useful.
            selection = "(" +
                "${MediaStore.MediaColumns.MIME_TYPE} LIKE 'text/%' OR " +
                "${MediaStore.MediaColumns.MIME_TYPE} LIKE '%pdf%' OR " +
                "${MediaStore.MediaColumns.MIME_TYPE} LIKE '%document%' OR " +
                "${MediaStore.MediaColumns.MIME_TYPE} LIKE '%spreadsheet%' OR " +
                "${MediaStore.MediaColumns.MIME_TYPE} LIKE '%presentation%' OR " +
                "${MediaStore.MediaColumns.MIME_TYPE} LIKE '%zip%') AND ${MediaStore.MediaColumns.SIZE} > 0"
            args = null
        }
        runCatching {
            context.contentResolver.query(collection, proj, selection, args,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val mimeIdx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val dateIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val bucketIdx = if (bucketCol != null) c.getColumnIndex(bucketCol) else -1
                while (c.moveToNext() && out.size < limit * 2) {
                    val id = c.getLong(idIdx)
                    val name = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else "file_$id"
                    val size = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L
                    if (size <= 0) continue
                    val mime = if (mimeIdx >= 0) c.getString(mimeIdx).orEmpty() else ""
                    val bucket = if (bucketIdx >= 0) c.getString(bucketIdx).orEmpty() else ""
                    val date = if (dateIdx >= 0) c.getLong(dateIdx) * 1000 else 0L
                    out.add(ScannedFile(ContentUris.withAppendedId(collection, id), name, size, mime, bucket, date))
                }
            }
        }
    }

    /** Files found on device that are not yet in the cloud manifest. */
    fun pending(scanned: List<ScannedFile>, manifest: List<CloudManifestEntry>, approved: Set<String>): List<ScannedFile> {
        val done = manifest.map { it.sourceUri }.toSet()
        val doneNames = manifest.map { it.originalName + ":" + it.size }.toSet()
        return scanned.filter {
            it.uri.toString() !in done &&
            (it.name + ":" + it.size) !in doneNames &&
            it.category in approved
        }
    }
}
