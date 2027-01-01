package com.example.cloudnest.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.concurrent.ConcurrentHashMap

/**
 * Encrypted settings with an in-memory copy. Reading an encrypted preference decrypts it every time, which
 * made the interface sluggish when many values were read per frame, so every value is read once at start.
 */
class Settings(context: Context) {

    private val prefs: SharedPreferences = run {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "cloudnest_secure",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private val cache = ConcurrentHashMap<String, Any>()

    init {
        for ((key, value) in prefs.all) {
            if (value != null) cache[key] = value
        }
    }

    private fun str(key: String): String = cache[key] as? String ?: ""

    private fun putStr(key: String, value: String) {
        cache[key] = value
        prefs.edit().putString(key, value).apply()
    }

    private fun bool(key: String, default: Boolean): Boolean = cache[key] as? Boolean ?: default

    private fun putBool(key: String, value: Boolean) {
        cache[key] = value
        prefs.edit().putBoolean(key, value).apply()
    }

    private fun long(key: String): Long = cache[key] as? Long ?: 0L

    private fun putLong(key: String, value: Long) {
        cache[key] = value
        prefs.edit().putLong(key, value).apply()
    }

    private fun int(key: String, default: Int): Int = cache[key] as? Int ?: default

    private fun putInt(key: String, value: Int) {
        cache[key] = value
        prefs.edit().putInt(key, value).apply()
    }

    private fun strings(key: String): Set<String>? =
        (cache[key] as? Set<*>)?.filterIsInstance<String>()?.toSet()

    private fun putStrings(key: String, value: Set<String>) {
        cache[key] = value
        prefs.edit().putStringSet(key, value).apply()
    }

    var botToken: String
        get() = str("bot_token")
        set(value) = putStr("bot_token", value)

    var chatId: String
        get() = str("chat_id")
        set(value) = putStr("chat_id", value)

    var chatTitle: String
        get() = str("chat_title")
        set(value) = putStr("chat_title", value)

    var onboardingDone: Boolean
        get() = bool("onboarding_done", false)
        set(value) = putBool("onboarding_done", value)

    var permissionsStepDone: Boolean
        get() = bool("permissions_done", false)
        set(value) = putBool("permissions_done", value)

    /** Back up everything that is already on the phone. */
    var backupAll: Boolean
        get() = bool("backup_all", false)
        set(value) = putBool("backup_all", value)

    /** Back up files that appear after [autoSaveSince] (new downloads, photos, recordings). */
    var autoSaveNew: Boolean
        get() = bool("auto_save_new", false)
        set(value) = putBool("auto_save_new", value)

    var autoSaveSince: Long
        get() = long("auto_save_since")
        set(value) = putLong("auto_save_since", value)

    var autoDelete: Boolean
        get() = bool("auto_delete", false)
        set(value) = putBool("auto_delete", value)

    var deleteDelayHours: Int
        get() = int("delete_delay_hours", 0)
        set(value) = putInt("delete_delay_hours", value)

    var wifiOnly: Boolean
        get() = bool("wifi_only", true)
        set(value) = putBool("wifi_only", value)

    var excludedFolders: Set<String>
        get() = strings("excluded_folders") ?: emptySet()
        set(value) = putStrings("excluded_folders", value)

    var categoryKeys: Set<String>
        get() = strings("categories") ?: Category.shown.map { it.key }.toSet()
        set(value) = putStrings("categories", value)

    var lastBackupAt: Long
        get() = long("last_backup_at")
        set(value) = putLong("last_backup_at", value)

    var lastError: String
        get() = str("last_error")
        set(value) = putStr("last_error", value)

    var indexMessageId: Long
        get() = long("index_message_id")
        set(value) = putLong("index_message_id", value)

    var indexSavedAt: Long
        get() = long("index_saved_at")
        set(value) = putLong("index_saved_at", value)

    var pausedUntil: Long
        get() = long("paused_until")
        set(value) = putLong("paused_until", value)

    var chargingOnly: Boolean
        get() = bool("charging_only", false)
        set(value) = putBool("charging_only", value)

    var appLock: Boolean
        get() = bool("app_lock", false)
        set(value) = putBool("app_lock", value)

    var pendingCount: Int
        get() = int("pending_count", 0)
        set(value) = putInt("pending_count", value)

    /** "bot" keeps files in a channel through a bot, "user" keeps them in Saved Messages of the person's own account. */
    var mode: String
        get() = str("mode").ifBlank { "bot" }
        set(value) = putStr("mode", value)

    var apiId: Int
        get() = int("api_id", 0)
        set(value) = putInt("api_id", value)

    var apiHash: String
        get() = str("api_hash")
        set(value) = putStr("api_hash", value)

    var tdKey: String
        get() = str("td_key")
        set(value) = putStr("td_key", value)

    var userLoggedIn: Boolean
        get() = bool("user_logged_in", false)
        set(value) = putBool("user_logged_in", value)

    /** Pack many small files into one zip document so far fewer messages are needed. */
    var bundleSmall: Boolean
        get() = bool("bundle_small", true)
        set(value) = putBool("bundle_small", value)

    /** "system", "light" or "dark". */
    var themeMode: String
        get() = str("theme_mode").ifBlank { "system" }
        set(value) = putStr("theme_mode", value)

    var accent: String
        get() = str("accent").ifBlank { "teal" }
        set(value) = putStr("accent", value)

    val isUserMode: Boolean
        get() = mode == "user"

    val isConfigured: Boolean
        get() = if (isUserMode) userLoggedIn else botToken.isNotBlank() && chatId.isNotBlank()

    val backupActive: Boolean
        get() = backupAll || autoSaveNew

    fun enabledCategories(): Set<Category> = categoryKeys.map { Category.fromKey(it) }.toSet()

    fun disconnect() {
        cache.clear()
        cache["onboarding_done"] = true
        prefs.edit().clear().putBoolean("onboarding_done", true).apply()
    }
}
