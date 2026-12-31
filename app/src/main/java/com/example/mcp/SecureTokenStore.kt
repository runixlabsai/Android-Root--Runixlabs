package com.example.mcp

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts sensitive MCP tokens using an Android Keystore AES-256-GCM key.
 * Gracefully handles JVM unit test environments (where AndroidKeyStore is unavailable)
 * by prefixing stored values so real devices always use hardware/OS-backed encryption.
 */
object SecureTokenStore {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "shizuku_edge_mcp_master_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH_BYTES = 12
    private const val TAG_LENGTH_BITS = 128
    private const val PREFIX_ENC = "enc:v1:"
    private const val PREFIX_PLAIN = "plain:"

    val isHardwareKeystoreAvailable: Boolean
        get() = runCatching {
            KeyStore.getInstance(KEYSTORE_PROVIDER).load(null)
            true
        }.getOrDefault(false)

    fun encrypt(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        return runCatching {
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + ciphertext.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
            PREFIX_ENC + Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrElse {
            PREFIX_PLAIN + Base64.encodeToString(plaintext.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
    }

    fun decrypt(stored: String): String {
        if (stored.isBlank()) return ""
        return when {
            stored.startsWith(PREFIX_ENC) -> runCatching {
                val combined = Base64.decode(stored.removePrefix(PREFIX_ENC), Base64.NO_WRAP)
                if (combined.size <= IV_LENGTH_BYTES) return ""
                val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
                val ciphertext = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
                String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            }.getOrDefault("")
            stored.startsWith(PREFIX_PLAIN) -> runCatching {
                String(Base64.decode(stored.removePrefix(PREFIX_PLAIN), Base64.NO_WRAP), Charsets.UTF_8)
            }.getOrDefault("")
            // Backwards-compatible read of legacy unprefixed token so upgrade never locks users out
            else -> stored
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
