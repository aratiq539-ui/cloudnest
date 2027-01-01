package com.example.cloudnest.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.graphics.drawable.toBitmap
import java.io.File

sealed interface UploadSource {
    data class Content(val uri: Uri) : UploadSource
    data class Local(val file: File) : UploadSource
}

object Thumbnailer {

    private const val MAX_SIDE = 320
    private const val MAX_BYTES = 190_000L

    fun create(context: Context, source: UploadSource, name: String, mime: String, out: File): Boolean =
        try {
            val raw = when {
                mime.startsWith("image/") -> decodeImage(context, source)
                mime.startsWith("video/") -> videoFrame(context, source)
                name.endsWith(".apk", ignoreCase = true) && source is UploadSource.Local -> apkIcon(context, source.file)
                else -> null
            }
            if (raw == null) {
                false
            } else {
                val flat = flatten(raw)
                var quality = 78
                do {
                    out.outputStream().use { flat.compress(Bitmap.CompressFormat.JPEG, quality, it) }
                    quality -= 15
                } while (out.length() > MAX_BYTES && quality > 20)
                out.length() in 1..MAX_BYTES
            }
        } catch (e: Throwable) {
            false
        }

    private fun decodeImage(context: Context, source: UploadSource): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(context, source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_SIDE && bounds.outHeight / (sample * 2) >= MAX_SIDE) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = openStream(context, source)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val degrees = openStream(context, source)?.use { stream ->
            when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun videoFrame(context: Context, source: UploadSource): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            when (source) {
                is UploadSource.Local -> retriever.setDataSource(source.file.path)
                is UploadSource.Content -> retriever.setDataSource(context, source.uri)
            }
            retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
        } finally {
            retriever.release()
        }
    }

    private fun apkIcon(context: Context, file: File): Bitmap? {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(file.path, 0) ?: return null
        val appInfo = info.applicationInfo ?: return null
        appInfo.sourceDir = file.path
        appInfo.publicSourceDir = file.path
        return appInfo.loadIcon(pm).toBitmap(MAX_SIDE, MAX_SIDE)
    }

    private fun openStream(context: Context, source: UploadSource) = when (source) {
        is UploadSource.Local -> source.file.inputStream()
        is UploadSource.Content -> context.contentResolver.openInputStream(source.uri)
    }

    /** JPEG has no transparency, so scale down and draw on white. */
    private fun flatten(src: Bitmap): Bitmap {
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(src.width, src.height))
        val w = maxOf(1, (src.width * scale).toInt())
        val h = maxOf(1, (src.height * scale).toInt())
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(src, w, h, true) else src
        val out = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(scaled, 0f, 0f, null)
        return out
    }
}
