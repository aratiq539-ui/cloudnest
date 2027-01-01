package com.example.cloudnest.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val isVideo: Boolean,
    val takenAt: Long,
    val bucket: String,
    val name: String,
) {
    val key: String get() = (if (isVideo) "v" else "i") + id
}

object MediaStoreSource {

    fun query(context: Context, buckets: Set<String>? = null): List<MediaItem> {
        val out = ArrayList<MediaItem>()
        collect(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, buckets, out)
        collect(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, buckets, out)
        out.sortByDescending { it.takenAt }
        return out
    }

    fun buckets(context: Context): List<Pair<String, Int>> =
        query(context)
            .groupingBy { it.bucket }
            .eachCount()
            .toList()
            .sortedByDescending { it.second }

    private fun collect(
        context: Context,
        base: Uri,
        isVideo: Boolean,
        buckets: Set<String>?,
        out: MutableList<MediaItem>,
    ) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_TAKEN,
        )
        context.contentResolver.query(base, projection, null, null, null)?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val bucketCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val addedCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val takenCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
            while (c.moveToNext()) {
                val bucket = c.getString(bucketCol) ?: "Other"
                if (buckets != null && bucket !in buckets) continue
                val id = c.getLong(idCol)
                val taken = c.getLong(takenCol).takeIf { it > 0 } ?: (c.getLong(addedCol) * 1000)
                out.add(
                    MediaItem(
                        id = id,
                        uri = ContentUris.withAppendedId(base, id),
                        isVideo = isVideo,
                        takenAt = taken,
                        bucket = bucket,
                        name = c.getString(nameCol) ?: "media_$id",
                    )
                )
            }
        }
    }
}
