package com.arx.cloudnest

import android.content.Context

class CloudNestPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("cloudnest", Context.MODE_PRIVATE)

    fun selected(): Set<String> = prefs.getStringSet(KEY_SELECTED, emptySet())?.toSet() ?: emptySet()
    fun saveSelected(value: Set<String>) {
        prefs.edit().putStringSet(KEY_SELECTED, value.toSet()).apply()
    }

    fun approved(): Set<String> = prefs.getStringSet(KEY_CATEGORIES, categories.toSet())?.toSet() ?: categories.toSet()
    fun saveApproved(value: Set<String>) {
        prefs.edit().putStringSet(KEY_CATEGORIES, value.toSet()).apply()
    }

    fun protectedUris(): Set<String> = prefs.getStringSet(KEY_PROTECTED, emptySet())?.toSet() ?: emptySet()
    fun protect(uri: String) {
        prefs.edit().putStringSet(KEY_PROTECTED, protectedUris() + uri).apply()
    }
    fun isProtected(uri: String): Boolean = protectedUris().contains(uri)

    fun theme(): String = prefs.getString(KEY_THEME, "dark") ?: "dark"
    fun setTheme(value: String) {
        prefs.edit().putString(KEY_THEME, value).apply()
    }

    companion object {
        private const val KEY_SELECTED = "selected"
        private const val KEY_CATEGORIES = "categories"
        private const val KEY_PROTECTED = "protected"
        private const val KEY_THEME = "theme"

        val categories = listOf("Photos", "Videos", "Documents", "Screenshots", "Audio", "Downloaded files")
    }
}
