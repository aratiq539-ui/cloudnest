package com.example.cloudnest.data

data class Folder(
    val id: String,
    val parentId: String,
    val name: String,
    val createdAt: Long,
)

data class CloudFile(
    val id: String,
    val folderId: String,
    val name: String,
    val mime: String,
    val size: Long,
    val createdAt: Long,
    val chunkCount: Int,
    val thumbId: String = "",
    val category: Category = Category.OTHER,
    val modifiedAt: Long = 0L,
    val bundleEntry: String = "",
    val starred: Boolean = false,
) {
    val displayDate: Long get() = if (modifiedAt > 0) modifiedAt else createdAt
}

data class Chunk(
    val fileId: String,
    val index: Int,
    val messageId: Long,
    val tgFileId: String,
    val size: Long,
)

data class ChatInfo(
    val id: String,
    val title: String,
)

data class BackupRow(
    val key: String,
    val path: String,
    val size: Long,
    val mtime: Long,
    val fileId: String,
    val uploadedAt: Long,
)

data class ActivityItem(
    val id: Long,
    val ts: Long,
    val kind: String,
    val text: String,
)

data class CategoryStat(
    val category: Category,
    val count: Int,
    val size: Long,
)
