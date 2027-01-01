package com.example.cloudnest.data

import android.content.Context
import android.media.MediaScannerConnection
import com.example.cloudnest.R
import com.example.cloudnest.net.StorageBackend
import com.example.cloudnest.ui.formatSize
import kotlinx.coroutines.delay
import java.io.File

/**
 * Removes files from the phone only when every one of these is true:
 *  - the file was uploaded, size-checked and recorded in the index,
 *  - the index was saved to Telegram after that upload,
 *  - the configured waiting time has passed,
 *  - the file on the phone is exactly the one that was uploaded (same size and modified time),
 *  - Telegram confirms right now that every stored part exists with the expected size.
 * If any check fails, or Telegram cannot be reached, the original stays where it is.
 */
object DeviceCleaner {

    private fun candidates(db: CloudDb, settings: Settings, now: Long, delayHours: Int): List<BackupRow> {
        val limit = minOf(now - delayHours * 3_600_000L, settings.indexSavedAt)
        return if (limit <= 0L) emptyList() else db.pendingDeletes(limit)
    }

    private fun isInsideStorage(file: File, root: String): Boolean = file.canonicalPath.startsWith("$root/")

    private fun isUnchanged(file: File, row: BackupRow, db: CloudDb): Boolean =
        file.length() == row.size && file.lastModified() == row.mtime && db.isComplete(row.fileId)

    /** How many files (and bytes) could be removed from the phone right now, ignoring the waiting time. */
    fun freeable(db: CloudDb, settings: Settings, now: Long): Pair<Int, Long> {
        val root = FileScanner.storageRoot().canonicalPath
        var count = 0
        var bytes = 0L
        for (row in candidates(db, settings, now, 0)) {
            val file = File(row.path)
            if (!isInsideStorage(file, root) || !file.exists()) continue
            if (file.length() == row.size && file.lastModified() == row.mtime) {
                count++
                bytes += row.size
            }
        }
        return count to bytes
    }

    suspend fun cleanup(
        context: Context,
        db: CloudDb,
        settings: Settings,
        api: StorageBackend,
        now: Long,
        delayHours: Int = settings.deleteDelayHours,
    ): Int {
        val root = FileScanner.storageRoot().canonicalPath
        val removed = ArrayList<String>()
        val verified = HashSet<String>()
        var freedBytes = 0L
        var unverified = 0

        suspend fun remoteConfirmed(fileId: String): Boolean {
            for (chunk in db.chunks(fileId)) {
                if (chunk.tgFileId in verified) continue
                val ok = api.verifyRemote(chunk.tgFileId, chunk.size)
                delay(25)
                if (!ok) return false
                verified.add(chunk.tgFileId)
            }
            return true
        }

        for (row in candidates(db, settings, now, delayHours)) {
            val file = File(row.path)
            if (!isInsideStorage(file, root)) continue
            if (!file.exists()) {
                db.markDeleted(row.key)
                continue
            }
            if (!isUnchanged(file, row, db)) continue
            if (!remoteConfirmed(row.fileId)) {
                unverified++
                continue
            }
            if (file.length() != row.size || file.lastModified() != row.mtime) continue
            if (file.delete()) {
                db.markDeleted(row.key)
                removed.add(row.path)
                freedBytes += row.size
            }
        }
        if (removed.isNotEmpty()) {
            MediaScannerConnection.scanFile(context, removed.toTypedArray(), null, null)
            db.logEvent("free", context.getString(R.string.act_freed, removed.size, formatSize(freedBytes)))
        }
        if (unverified > 0) {
            db.logEvent("error", context.getString(R.string.act_unverified, unverified))
        }
        return removed.size
    }
}
