package com.example.cloudnest.data

import android.content.Context
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BundleInput(
    val file: File,
    val size: Long,
    val mtime: Long,
    val name: String,
    val mime: String,
    val category: Category,
)

class BundleItem(val input: BundleInput, val folderId: String)

/**
 * Packs many small files into one zip, so a whole folder of photos needs one Telegram message instead of
 * hundreds. Entry "f/N" is file N, entry "t/N" is its thumbnail (photos, videos and app icons).
 */
object Bundler {

    private val THUMB_CATEGORIES = setOf(Category.PHOTO, Category.VIDEO, Category.APP)
    private val ALREADY_COMPRESSED = setOf(Category.PHOTO, Category.VIDEO, Category.AUDIO, Category.APP, Category.ARCHIVE)

    /** Returns, for every input, whether a thumbnail entry was written. */
    fun build(context: Context, inputs: List<BundleInput>, out: File): BooleanArray {
        val hasThumb = BooleanArray(inputs.size)
        ZipOutputStream(BufferedOutputStream(out.outputStream())).use { zip ->
            inputs.forEachIndexed { index, input ->
                if (input.file.length() != input.size || input.file.lastModified() != input.mtime) {
                    throw IOException("${input.name} changed while it was being packed")
                }
                zip.setLevel(if (input.category in ALREADY_COMPRESSED) Deflater.NO_COMPRESSION else Deflater.DEFAULT_COMPRESSION)
                zip.putNextEntry(ZipEntry("f/$index"))
                input.file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                if (input.file.length() != input.size || input.file.lastModified() != input.mtime) {
                    throw IOException("${input.name} changed while it was being packed")
                }
                if (input.category in THUMB_CATEGORIES) {
                    val thumb = File(context.cacheDir, "bthumb-${UUID.randomUUID()}.jpg")
                    try {
                        if (Thumbnailer.create(context, UploadSource.Local(input.file), input.name, input.mime, thumb)) {
                            zip.setLevel(Deflater.NO_COMPRESSION)
                            zip.putNextEntry(ZipEntry("t/$index"))
                            thumb.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                            hasThumb[index] = true
                        }
                    } finally {
                        thumb.delete()
                    }
                }
            }
        }
        return hasThumb
    }
}
