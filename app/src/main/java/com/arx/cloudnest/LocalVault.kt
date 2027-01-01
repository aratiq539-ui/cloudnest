package com.arx.cloudnest

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.OutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class LocalVault(private val context: Context) {
    private val alias = "CloudNestVaultAES"
    private val directory = File(context.filesDir, "vault").apply { mkdirs() }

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

    /** Creates an AES-256-GCM encrypted backup in app-private storage. */
    fun backup(uri: Uri, displayName: String): File {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())

        val safeName = displayName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(100)
            .ifBlank { "backup" }
        val outputFile = File(directory, "${System.currentTimeMillis()}_$safeName.cnv")
        val temporaryFile = File(directory, "${outputFile.name}.partial")

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Cannot read the selected file")
            input.use { source ->
                temporaryFile.outputStream().buffered().use { rawOutput ->
                    rawOutput.write(cipher.iv.size)
                    rawOutput.write(cipher.iv)
                    CipherOutputStream(rawOutput, cipher).use { encryptedOutput ->
                        source.copyTo(encryptedOutput)
                    }
                }
            }
            check(temporaryFile.renameTo(outputFile)) { "Could not finalize encrypted backup" }
            return outputFile
        } catch (error: Exception) {
            temporaryFile.delete()
            outputFile.delete()
            throw error
        }
    }

    /** Reads the entire encrypted stream so GCM authentication is checked. */
    fun verify(file: File): Boolean = runCatching {
        openDecryptedInput(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (input.read(buffer) != -1) Unit
        }
        true
    }.getOrDefault(false)

    fun restore(file: File, output: OutputStream) {
        openDecryptedInput(file).use { input -> input.copyTo(output) }
    }

    private fun openDecryptedInput(file: File): CipherInputStream {
        val raw = file.inputStream().buffered()
        try {
            val ivLength = raw.read()
            require(ivLength in 12..16) { "Invalid encrypted backup header" }
            val iv = ByteArray(ivLength)
            var offset = 0
            while (offset < ivLength) {
                val count = raw.read(iv, offset, ivLength - offset)
                if (count < 0) error("Encrypted backup is incomplete")
                offset += count
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            return CipherInputStream(raw, cipher)
        } catch (error: Exception) {
            raw.close()
            throw error
        }
    }

    fun items(): List<File> = directory.listFiles()
        ?.filter { it.isFile && it.extension == "cnv" }
        ?.sortedByDescending { it.lastModified() }
        ?: emptyList()

    fun totalBytes(): Long = items().sumOf { it.length() }
}
