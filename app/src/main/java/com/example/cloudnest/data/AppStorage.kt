package com.example.cloudnest.data

import android.content.Context
import java.io.File

/** What the app itself keeps on the phone: only a small file list and removable preview caches. */
object AppStorage {

    fun cacheBytes(context: Context): Long =
        listOf("thumbs", "previews").sumOf { size(File(context.cacheDir, it)) }

    fun indexBytes(context: Context): Long = context.getDatabasePath("cloudnest.db").length()

    fun clearCache(context: Context) {
        listOf("thumbs", "previews").forEach { File(context.cacheDir, it).deleteRecursively() }
        ThumbCache.clearMemory()
    }

    private fun size(file: File): Long =
        if (file.isFile) file.length() else file.listFiles()?.sumOf { size(it) } ?: 0L
}
