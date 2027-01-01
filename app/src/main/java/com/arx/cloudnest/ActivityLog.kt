package com.arx.cloudnest

import android.content.Context
import java.io.File

class ActivityLog(context: Context) {
    private val file = File(context.filesDir, "activity.log")

    @Synchronized
    fun add(message: String) {
        val safeMessage = message.replace('\n', ' ').take(500)
        file.appendText("${System.currentTimeMillis()} | $safeMessage\n")
    }

    @Synchronized
    fun read(): String = if (file.exists()) file.readText().takeLast(16_000) else "No activity yet."

    @Synchronized
    fun clear() {
        file.writeText("")
    }
}
