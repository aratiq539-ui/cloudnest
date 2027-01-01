package com.example.cloudnest.data

import android.webkit.MimeTypeMap

enum class Category(val key: String) {
    PHOTO("photo"),
    VIDEO("video"),
    AUDIO("audio"),
    DOCUMENT("doc"),
    APP("app"),
    ARCHIVE("archive"),
    OTHER("other");

    companion object {
        private val EXT_IMAGE = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "dng", "tiff")
        private val EXT_VIDEO = setOf("mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v", "ts", "flv", "wmv", "mpeg", "mpg")
        private val EXT_AUDIO = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "opus", "amr", "wma", "mid")
        private val EXT_DOC = setOf(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "rtf",
            "odt", "ods", "epub", "json", "xml", "html", "htm", "md",
        )
        private val EXT_APP = setOf("apk", "xapk", "apks", "aab", "apkm")
        private val EXT_ARCHIVE = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")

        /** Categories shown in the app. Installer files (apps) are left out: apps stay on the phone. */
        val shown: List<Category>
            get() = entries.filter { it != APP }

        fun fromKey(key: String): Category = entries.firstOrNull { it.key == key } ?: OTHER

        fun of(name: String, mime: String): Category {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                ext in EXT_APP -> APP
                ext in EXT_IMAGE || mime.startsWith("image/") -> PHOTO
                ext in EXT_VIDEO || mime.startsWith("video/") -> VIDEO
                ext in EXT_AUDIO || mime.startsWith("audio/") -> AUDIO
                ext in EXT_DOC || mime.startsWith("text/") -> DOCUMENT
                ext in EXT_ARCHIVE -> ARCHIVE
                else -> OTHER
            }
        }
    }
}

fun guessMime(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
}
