package com.arx.cloudnest

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores secrets (Telegram bot token, AI API key) encrypted with an
 * Android Keystore AES-GCM key. Plain SharedPreferences only hold ciphertext.
 */
class SecureStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("cloudnest_secure", Context.MODE_PRIVATE)
    private val alias = "CloudNestSecretAES"

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun put(key: String, value: String) {
        if (value.isBlank()) {
            prefs.edit().remove(key).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val combined = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(key, Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
    }

    fun get(key: String): String {
        val stored = prefs.getString(key, null) ?: return ""
        return runCatching {
            val combined = Base64.decode(stored, Base64.NO_WRAP)
            val ivLength = 12
            require(combined.size > ivLength)
            val iv = combined.copyOfRange(0, ivLength)
            val cipherText = combined.copyOfRange(ivLength, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun remove(key: String) = prefs.edit().remove(key).apply()
    fun has(key: String): Boolean = get(key).isNotBlank()

    companion object {
        const val KEY_BOT_TOKEN = "tg_bot_token"
        const val KEY_AI_API_KEY = "ai_api_key"
        const val KEY_TDLIB_API_HASH = "tdlib_api_hash"
    }
}
