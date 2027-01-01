package com.example.cloudnest.data

import android.os.Environment
import java.io.File

data class Candidate(
    val file: File,
    val relativeDir: String,
    val size: Long,
    val mtime: Long,
) {
    val key: String get() = FileScanner.keyOf(file.path, size, mtime)
}

object FileScanner {

    const val ROOT_FILES = "(root)"
    private const val OWN_DOWNLOADS = "Download/CloudNest"
    private const val MAX_DEPTH = 14
    private const val SETTLE_MS = 20_000L
    private val PARTIAL_EXT = setOf("crdownload", "part", "tmp", "download", "partial", "opdownload", "!ut", "temp")

    @Suppress("DEPRECATION")
    fun storageRoot(): File = Environment.getExternalStorageDirectory()

    fun keyOf(path: String, size: Long, mtime: Long) = "$path|$size|$mtime"

    /** Names of the folders directly under the phone's storage, plus "(root)" when loose files exist. */
    fun topLevelFolders(): List<String> {
        val entries = storageRoot().listFiles().orEmpty()
        val folders = entries.filter { it.isDirectory && !it.name.startsWith(".") }
            .map { it.name }
            .sortedBy { it.lowercase() }
        val hasLooseFiles = entries.any { it.isFile && !it.name.startsWith(".") }
        return (if (hasLooseFiles) listOf(ROOT_FILES) else emptyList()) + folders
    }

    /** Files that are not backed up yet, newest first. Files still being written are skipped. */
    fun scan(settings: Settings, done: Set<String>, now: Long): List<Candidate> {
        val root = storageRoot()
        val excluded = settings.excludedFolders
        val categories = settings.enabledCategories()
        val since = if (settings.backupAll) 0L else settings.autoSaveSince
        val out = ArrayList<Candidate>()

        root.walkTopDown()
            .maxDepth(MAX_DEPTH)
            .onEnter { dir -> shouldEnter(root, dir, excluded) }
            .forEach { f ->
                if (!f.isFile) return@forEach
                val name = f.name
                if (name.startsWith(".")) return@forEach
                if (f.parentFile == root && ROOT_FILES in excluded) return@forEach
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext in PARTIAL_EXT) return@forEach
                val size = f.length()
                if (size <= 0L) return@forEach
                val mtime = f.lastModified()
                if (now - mtime < SETTLE_MS) return@forEach
                if (mtime < since) return@forEach
                val category = Category.of(name, guessMime(name))
                if (category == Category.APP || category !in categories) return@forEach
                if (keyOf(f.path, size, mtime) in done) return@forEach
                val dir = f.parentFile?.relativeTo(root)?.path.orEmpty()
                out.add(Candidate(f, dir, size, mtime))
            }
        out.sortByDescending { it.mtime }
        return out
    }

    private fun shouldEnter(root: File, dir: File, excluded: Set<String>): Boolean {
        if (dir == root) return true
        val rel = dir.relativeTo(root).path
        val top = rel.substringBefore('/')
        return when {
            dir.name.startsWith(".") -> false
            top in excluded -> false
            rel == "Android/data" || rel == "Android/obb" -> false
            rel == OWN_DOWNLOADS -> false
            else -> true
        }
    }
}
