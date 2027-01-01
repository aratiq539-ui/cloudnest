package com.example.cloudnest.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class CloudDb(context: Context) : SQLiteOpenHelper(context, "cloudnest.db", null, 5) {

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE folders (" +
                "id TEXT PRIMARY KEY, parent_id TEXT NOT NULL, name TEXT NOT NULL, created_at INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE files (" +
                "id TEXT PRIMARY KEY, folder_id TEXT NOT NULL, name TEXT NOT NULL, mime TEXT NOT NULL, " +
                "size INTEGER NOT NULL, created_at INTEGER NOT NULL, chunk_count INTEGER NOT NULL, " +
                "thumb_id TEXT NOT NULL DEFAULT '', category TEXT NOT NULL DEFAULT 'other', " +
                "modified_at INTEGER NOT NULL DEFAULT 0, bundle_entry TEXT NOT NULL DEFAULT '', starred INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL(
            "CREATE TABLE chunks (" +
                "file_id TEXT NOT NULL REFERENCES files(id) ON DELETE CASCADE, idx INTEGER NOT NULL, " +
                "message_id INTEGER NOT NULL, tg_file_id TEXT NOT NULL, size INTEGER NOT NULL, " +
                "PRIMARY KEY (file_id, idx))"
        )
        db.execSQL(
            "CREATE TABLE backup_items (" +
                "key TEXT PRIMARY KEY, uploaded_at INTEGER NOT NULL, file_id TEXT NOT NULL, " +
                "path TEXT NOT NULL DEFAULT '', size INTEGER NOT NULL DEFAULT 0, " +
                "mtime INTEGER NOT NULL DEFAULT 0, deleted_at INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL("CREATE INDEX idx_files_folder ON files(folder_id)")
        db.execSQL("CREATE INDEX idx_files_category ON files(category)")
        db.execSQL("CREATE INDEX idx_folders_parent ON folders(parent_id)")
        db.execSQL(ACTIVITY_TABLE)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 4) db.execSQL(ACTIVITY_TABLE)
        if (oldVersion < 5) db.execSQL("ALTER TABLE files ADD COLUMN starred INTEGER NOT NULL DEFAULT 0")
        if (oldVersion == 2) {
            db.execSQL("ALTER TABLE files ADD COLUMN bundle_entry TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE files ADD COLUMN bundle_entry TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE files ADD COLUMN thumb_id TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE files ADD COLUMN category TEXT NOT NULL DEFAULT 'other'")
            db.execSQL("ALTER TABLE files ADD COLUMN modified_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE backup_items ADD COLUMN path TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE backup_items ADD COLUMN size INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE backup_items ADD COLUMN mtime INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE backup_items ADD COLUMN deleted_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_files_category ON files(category)")
            db.rawQuery("SELECT id, name, mime FROM files", null).use { c ->
                while (c.moveToNext()) {
                    db.execSQL(
                        "UPDATE files SET category = ? WHERE id = ?",
                        arrayOf(Category.of(c.getString(1), c.getString(2)).key, c.getString(0)),
                    )
                }
            }
        }
    }

    // ---------- folders ----------

    fun folders(parentId: String): List<Folder> =
        readableDatabase.rawQuery(
            "SELECT id, parent_id, name, created_at FROM folders WHERE parent_id = ? ORDER BY name COLLATE NOCASE",
            arrayOf(parentId),
        ).use { readFolders(it) }

    fun folder(id: String): Folder? =
        readableDatabase.rawQuery(
            "SELECT id, parent_id, name, created_at FROM folders WHERE id = ?",
            arrayOf(id),
        ).use { readFolders(it) }.firstOrNull()

    fun ancestors(folderId: String): List<Folder> {
        val chain = ArrayList<Folder>()
        var current = folderId
        while (current != ROOT) {
            val f = folder(current) ?: break
            chain.add(0, f)
            current = f.parentId
        }
        return chain
    }

    fun insertFolder(parentId: String, name: String): Folder {
        val folder = Folder(UUID.randomUUID().toString(), parentId, name, System.currentTimeMillis())
        writableDatabase.insertOrThrow("folders", null, ContentValues().apply {
            put("id", folder.id)
            put("parent_id", folder.parentId)
            put("name", folder.name)
            put("created_at", folder.createdAt)
        })
        return folder
    }

    fun findOrCreateFolder(parentId: String, name: String): String {
        readableDatabase.rawQuery(
            "SELECT id FROM folders WHERE parent_id = ? AND name = ? LIMIT 1",
            arrayOf(parentId, name),
        ).use { c -> if (c.moveToFirst()) return c.getString(0) }
        return insertFolder(parentId, name).id
    }

    fun renameFolder(id: String, name: String) {
        writableDatabase.update("folders", ContentValues().apply { put("name", name) }, "id = ?", arrayOf(id))
    }

    fun folderTreeIds(rootId: String): List<String> {
        val ids = ArrayList<String>()
        val queue = ArrayDeque<String>()
        queue.add(rootId)
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            ids.add(id)
            folders(id).forEach { queue.add(it.id) }
        }
        return ids
    }

    fun filesInTree(rootId: String): List<CloudFile> =
        folderTreeIds(rootId).flatMap { files(it) }

    fun deleteFolderTree(rootId: String) {
        val ids = folderTreeIds(rootId)
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id ->
                db.delete("files", "folder_id = ?", arrayOf(id))
                db.delete("folders", "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------- files ----------

    fun files(folderId: String): List<CloudFile> =
        readableDatabase.rawQuery(
            "SELECT $FILE_COLS FROM files WHERE folder_id = ? ORDER BY name COLLATE NOCASE",
            arrayOf(folderId),
        ).use { readFiles(it) }

    fun file(id: String): CloudFile? =
        readableDatabase.rawQuery("SELECT $FILE_COLS FROM files WHERE id = ?", arrayOf(id))
            .use { readFiles(it) }.firstOrNull()

    fun search(query: String): List<CloudFile> {
        val escaped = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return readableDatabase.rawQuery(
            "SELECT $FILE_COLS FROM files WHERE name LIKE ? ESCAPE '\\' ORDER BY created_at DESC LIMIT 200",
            arrayOf("%$escaped%"),
        ).use { readFiles(it) }
    }

    fun recent(limit: Int): List<CloudFile> =
        readableDatabase.rawQuery(
            "SELECT $FILE_COLS FROM files ORDER BY created_at DESC LIMIT $limit",
            null,
        ).use { readFiles(it) }

    fun byCategory(category: Category?, limit: Int): List<CloudFile> {
        val where = if (category == null) "" else "WHERE category = ?"
        val args = if (category == null) null else arrayOf(category.key)
        return readableDatabase.rawQuery(
            "SELECT $FILE_COLS FROM files $where " +
                "ORDER BY CASE WHEN modified_at > 0 THEN modified_at ELSE created_at END DESC LIMIT $limit",
            args,
        ).use { readFiles(it) }
    }

    fun starred(limit: Int): List<CloudFile> =
        readableDatabase.rawQuery(
            "SELECT $FILE_COLS FROM files WHERE starred = 1 " +
                "ORDER BY CASE WHEN modified_at > 0 THEN modified_at ELSE created_at END DESC LIMIT $limit",
            null,
        ).use { readFiles(it) }

    fun setStarred(id: String, starred: Boolean) {
        writableDatabase.update(
            "files",
            ContentValues().apply { put("starred", if (starred) 1 else 0) },
            "id = ?",
            arrayOf(id),
        )
    }

    fun stats(): List<CategoryStat> =
        readableDatabase.rawQuery(
            "SELECT category, COUNT(*), COALESCE(SUM(size), 0) FROM files GROUP BY category",
            null,
        ).use { c ->
            val out = ArrayList<CategoryStat>()
            while (c.moveToNext()) {
                out.add(CategoryStat(Category.fromKey(c.getString(0)), c.getInt(1), c.getLong(2)))
            }
            out
        }

    fun insertFile(file: CloudFile, chunks: List<Chunk>) = insertFiles(listOf(file), chunks)

    fun insertFiles(files: List<CloudFile>, chunks: List<Chunk>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            files.forEach { file ->
                db.insertOrThrow("files", null, ContentValues().apply {
                    put("id", file.id)
                    put("folder_id", file.folderId)
                    put("name", file.name)
                    put("mime", file.mime)
                    put("size", file.size)
                    put("created_at", file.createdAt)
                    put("chunk_count", file.chunkCount)
                    put("thumb_id", file.thumbId)
                    put("category", file.category.key)
                    put("modified_at", file.modifiedAt)
                    put("bundle_entry", file.bundleEntry)
                    put("starred", if (file.starred) 1 else 0)
                })
            }
            chunks.forEach { c ->
                db.insertOrThrow("chunks", null, ContentValues().apply {
                    put("file_id", c.fileId)
                    put("idx", c.index)
                    put("message_id", c.messageId)
                    put("tg_file_id", c.tgFileId)
                    put("size", c.size)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** How many stored parts still point at this Telegram file (a bundle is shared by many files). */
    fun chunkRefs(tgFileId: String): Int =
        scalar("SELECT COUNT(*) FROM chunks WHERE tg_file_id = '" + tgFileId.replace("'", "''") + "'").toInt()

    fun renameFile(id: String, name: String) {
        writableDatabase.update("files", ContentValues().apply { put("name", name) }, "id = ?", arrayOf(id))
    }

    fun deleteFile(id: String) {
        writableDatabase.delete("files", "id = ?", arrayOf(id))
    }

    fun chunks(fileId: String): List<Chunk> =
        readableDatabase.rawQuery(
            "SELECT file_id, idx, message_id, tg_file_id, size FROM chunks WHERE file_id = ? ORDER BY idx",
            arrayOf(fileId),
        ).use { readChunks(it) }

    /** True when the file row exists and every one of its parts is recorded. */
    fun isComplete(fileId: String): Boolean {
        val f = file(fileId) ?: return false
        return f.chunkCount > 0 && chunks(fileId).size == f.chunkCount
    }

    // ---------- phone backup bookkeeping ----------

    fun backedUpKeys(): Set<String> =
        readableDatabase.rawQuery("SELECT key FROM backup_items", null).use { c ->
            val out = HashSet<String>()
            while (c.moveToNext()) out.add(c.getString(0))
            out
        }

    fun markBackedUp(key: String, fileId: String, path: String, size: Long, mtime: Long) {
        writableDatabase.insertWithOnConflict("backup_items", null, ContentValues().apply {
            put("key", key)
            put("uploaded_at", System.currentTimeMillis())
            put("file_id", fileId)
            put("path", path)
            put("size", size)
            put("mtime", mtime)
            put("deleted_at", 0)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun pendingDeletes(uploadedBefore: Long): List<BackupRow> =
        readableDatabase.rawQuery(
            "SELECT key, path, size, mtime, file_id, uploaded_at FROM backup_items " +
                "WHERE deleted_at = 0 AND path != '' AND file_id != '' AND uploaded_at <= ? ORDER BY uploaded_at",
            arrayOf(uploadedBefore.toString()),
        ).use { c ->
            val out = ArrayList<BackupRow>()
            while (c.moveToNext()) {
                out.add(BackupRow(c.getString(0), c.getString(1), c.getLong(2), c.getLong(3), c.getString(4), c.getLong(5)))
            }
            out
        }

    fun markDeleted(key: String) {
        writableDatabase.update(
            "backup_items",
            ContentValues().apply { put("deleted_at", System.currentTimeMillis()) },
            "key = ?",
            arrayOf(key),
        )
    }

    fun backedUpCount(): Int = scalar("SELECT COUNT(*) FROM backup_items WHERE file_id != ''").toInt()

    fun deletedCount(): Int = scalar("SELECT COUNT(*) FROM backup_items WHERE deleted_at > 0").toInt()

    fun freedBytes(): Long = scalar("SELECT COALESCE(SUM(size), 0) FROM backup_items WHERE deleted_at > 0")

    // ---------- activity log ----------

    fun logEvent(kind: String, text: String) {
        val db = writableDatabase
        db.insert("activity", null, ContentValues().apply {
            put("ts", System.currentTimeMillis())
            put("kind", kind)
            put("text", text)
        })
        db.execSQL("DELETE FROM activity WHERE id NOT IN (SELECT id FROM activity ORDER BY id DESC LIMIT 200)")
    }

    fun activity(limit: Int): List<ActivityItem> =
        readableDatabase.rawQuery("SELECT id, ts, kind, text FROM activity ORDER BY id DESC LIMIT $limit", null)
            .use { c ->
                val out = ArrayList<ActivityItem>()
                while (c.moveToNext()) out.add(ActivityItem(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3)))
                out
            }

    fun latestUploadAt(): Long = scalar("SELECT COALESCE(MAX(uploaded_at), 0) FROM backup_items")

    private fun scalar(sql: String): Long =
        readableDatabase.rawQuery(sql, null).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    // ---------- index export / import ----------

    fun exportJson(): JSONObject {
        val folders = JSONArray()
        readableDatabase.rawQuery("SELECT id, parent_id, name, created_at FROM folders", null)
            .use { readFolders(it) }
            .forEach {
                folders.put(
                    JSONObject().put("id", it.id).put("parent", it.parentId)
                        .put("name", it.name).put("created", it.createdAt)
                )
            }
        val files = JSONArray()
        readableDatabase.rawQuery("SELECT $FILE_COLS FROM files", null)
            .use { readFiles(it) }
            .forEach {
                files.put(
                    JSONObject().put("id", it.id).put("folder", it.folderId).put("name", it.name)
                        .put("mime", it.mime).put("size", it.size).put("created", it.createdAt)
                        .put("chunks", it.chunkCount).put("thumb", it.thumbId)
                        .put("cat", it.category.key).put("mod", it.modifiedAt).put("entry", it.bundleEntry).put("star", it.starred)
                )
            }
        val chunks = JSONArray()
        readableDatabase.rawQuery("SELECT file_id, idx, message_id, tg_file_id, size FROM chunks", null)
            .use { readChunks(it) }
            .forEach {
                chunks.put(
                    JSONObject().put("file", it.fileId).put("idx", it.index)
                        .put("msg", it.messageId).put("tg", it.tgFileId).put("size", it.size)
                )
            }
        return JSONObject()
            .put("version", 2)
            .put("exportedAt", System.currentTimeMillis())
            .put("folders", folders)
            .put("files", files)
            .put("chunks", chunks)
    }

    fun importJson(root: JSONObject): Int {
        val version = root.optInt("version")
        require(version == 1 || version == 2) { "Unsupported index version" }
        val folders = root.getJSONArray("folders")
        val files = root.getJSONArray("files")
        val chunks = root.getJSONArray("chunks")
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("chunks", null, null)
            db.delete("files", null, null)
            db.delete("folders", null, null)
            for (i in 0 until folders.length()) {
                val o = folders.getJSONObject(i)
                db.insertOrThrow("folders", null, ContentValues().apply {
                    put("id", o.getString("id"))
                    put("parent_id", o.getString("parent"))
                    put("name", o.getString("name"))
                    put("created_at", o.getLong("created"))
                })
            }
            for (i in 0 until files.length()) {
                val o = files.getJSONObject(i)
                val name = o.getString("name")
                val mime = o.getString("mime")
                db.insertOrThrow("files", null, ContentValues().apply {
                    put("id", o.getString("id"))
                    put("folder_id", o.getString("folder"))
                    put("name", name)
                    put("mime", mime)
                    put("size", o.getLong("size"))
                    put("created_at", o.getLong("created"))
                    put("chunk_count", o.getInt("chunks"))
                    put("thumb_id", o.optString("thumb", ""))
                    put("category", o.optString("cat", Category.of(name, mime).key))
                    put("modified_at", o.optLong("mod", 0L))
                    put("bundle_entry", o.optString("entry", ""))
                    put("starred", if (o.optBoolean("star", false)) 1 else 0)
                })
            }
            for (i in 0 until chunks.length()) {
                val o = chunks.getJSONObject(i)
                db.insertOrThrow("chunks", null, ContentValues().apply {
                    put("file_id", o.getString("file"))
                    put("idx", o.getInt("idx"))
                    put("message_id", o.getLong("msg"))
                    put("tg_file_id", o.getString("tg"))
                    put("size", o.getLong("size"))
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return files.length()
    }

    // ---------- cursor helpers ----------

    private fun readFolders(c: Cursor): List<Folder> {
        val out = ArrayList<Folder>()
        while (c.moveToNext()) out.add(Folder(c.getString(0), c.getString(1), c.getString(2), c.getLong(3)))
        return out
    }

    private fun readFiles(c: Cursor): List<CloudFile> {
        val out = ArrayList<CloudFile>()
        while (c.moveToNext()) {
            out.add(
                CloudFile(
                    id = c.getString(0),
                    folderId = c.getString(1),
                    name = c.getString(2),
                    mime = c.getString(3),
                    size = c.getLong(4),
                    createdAt = c.getLong(5),
                    chunkCount = c.getInt(6),
                    thumbId = c.getString(7),
                    category = Category.fromKey(c.getString(8)),
                    modifiedAt = c.getLong(9),
                    bundleEntry = c.getString(10),
                    starred = c.getInt(11) != 0,
                )
            )
        }
        return out
    }

    private fun readChunks(c: Cursor): List<Chunk> {
        val out = ArrayList<Chunk>()
        while (c.moveToNext()) {
            out.add(Chunk(c.getString(0), c.getInt(1), c.getLong(2), c.getString(3), c.getLong(4)))
        }
        return out
    }

    companion object {
        const val ROOT = ""
        private const val ACTIVITY_TABLE =
            "CREATE TABLE IF NOT EXISTS activity (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, " +
                "kind TEXT NOT NULL, text TEXT NOT NULL)"
        private const val FILE_COLS =
            "id, folder_id, name, mime, size, created_at, chunk_count, thumb_id, category, modified_at, bundle_entry, starred"
    }
}
