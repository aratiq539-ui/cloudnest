package com.example.cloudnest.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.cloudnest.net.StorageBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

object ThumbCache {

    private val memory = LruCache<String, ImageBitmap>(250)
    private val bundleLocks = ConcurrentHashMap<String, Mutex>()

    private fun safe(text: String) = text.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(120)

    private fun thumbDir(context: Context) = File(context.cacheDir, "thumbs").apply { mkdirs() }

    suspend fun load(context: Context, api: StorageBackend, thumbId: String): ImageBitmap? {
        if (thumbId.isBlank()) return null
        memory.get(thumbId)?.let { return it }
        return withContext(Dispatchers.IO) {
            val file = if (thumbId.startsWith("bundle:")) {
                bundleThumb(context, api, thumbId)
            } else {
                val target = File(thumbDir(context), safe(thumbId))
                if (!target.exists() || target.length() == 0L) {
                    try {
                        api.downloadToFile(thumbId, target) { }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        target.delete()
                    }
                }
                target
            }
            val bitmap = if (file != null && file.exists() && file.length() > 0) {
                BitmapFactory.decodeFile(file.path)?.asImageBitmap()
            } else {
                null
            }
            if (bitmap != null) memory.put(thumbId, bitmap)
            bitmap
        }
    }

    /** "bundle:<telegramFileId>:<index>": all thumbnails of a bundle are unpacked from one download. */
    private suspend fun bundleThumb(context: Context, api: StorageBackend, thumbId: String): File? {
        val parts = thumbId.split(':', limit = 3)
        if (parts.size != 3) return null
        val tgId = parts[1]
        val dir = thumbDir(context)
        val target = File(dir, "b-${safe(tgId)}-${parts[2]}")
        if (target.exists() && target.length() > 0) return target
        val lock = bundleLocks.getOrPut(tgId) { Mutex() }
        lock.withLock {
            if (target.exists() && target.length() > 0) return target
            val marker = File(dir, "b-${safe(tgId)}.done")
            if (!marker.exists()) {
                val zipFile = File(context.cacheDir, "bundle-thumbs-${safe(tgId)}.zip")
                try {
                    api.downloadToFile(tgId, zipFile) { }
                    ZipFile(zipFile).use { zip ->
                        val entries = zip.entries()
                        while (entries.hasMoreElements()) {
                            val entry = entries.nextElement()
                            if (!entry.name.startsWith("t/")) continue
                            val index = entry.name.removePrefix("t/")
                            if (index.any { !it.isDigit() }) continue
                            zip.getInputStream(entry).use { input ->
                                File(dir, "b-${safe(tgId)}-$index").outputStream().use { input.copyTo(it) }
                            }
                        }
                    }
                    marker.writeText("ok")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return null
                } finally {
                    zipFile.delete()
                }
            }
        }
        return if (target.exists() && target.length() > 0) target else null
    }

    fun clearMemory() {
        memory.evictAll()
    }

    fun cleanOld(context: Context, thumbsMaxAgeMs: Long, previewsMaxAgeMs: Long) {
        val now = System.currentTimeMillis()
        File(context.cacheDir, "thumbs").listFiles()?.forEach {
            if (now - it.lastModified() > thumbsMaxAgeMs) it.delete()
        }
        File(context.cacheDir, "previews").listFiles()?.forEach {
            if (now - it.lastModified() > previewsMaxAgeMs) it.delete()
        }
    }
}
