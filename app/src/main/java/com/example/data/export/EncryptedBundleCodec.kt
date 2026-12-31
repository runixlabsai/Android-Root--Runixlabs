package com.example.data.export

import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Passphrase-encrypted AES-256-GCM bundle codec using PBKDF2-HMAC-SHA256
 * (random 16-byte salt, random 12-byte IV) so users can safely back up and
 * transfer tasks, rules, and profiles across devices without leaking secrets.
 */
object EncryptedBundleCodec {
    private const val FORMAT_ID = "shizuku_edge_encrypted_bundle_v1"
    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun encrypt(plainJson: String, passphrase: String): Result<String> = runCatching {
        require(passphrase.length >= 6) { "Passphrase must be at least 6 characters." }
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
        val key = deriveKey(passphrase, salt)

        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))

        JSONObject()
            .put("format", FORMAT_ID)
            .put("kdf", KDF_ALGORITHM)
            .put("iterations", ITERATIONS)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .toString(2)
    }

    fun decrypt(envelopeJson: String, passphrase: String): Result<String> = runCatching {
        val obj = JSONObject(envelopeJson)
        require(obj.optString("format") == FORMAT_ID) { "Not an encrypted Android-Root--Runixlabs bundle." }
        require(passphrase.isNotEmpty()) { "Passphrase is required." }

        val iterations = obj.optInt("iterations", ITERATIONS).coerceIn(10_000, 500_000)
        val salt = Base64.decode(obj.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(obj.getString("iv"), Base64.NO_WRAP)
        val ciphertext = Base64.decode(obj.getString("ciphertext"), Base64.NO_WRAP)

        val key = deriveKey(passphrase, salt, iterations)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    fun isEncryptedEnvelope(raw: String): Boolean =
        raw.contains("\"format\"") && raw.contains(FORMAT_ID)

    private fun deriveKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int = ITERATIONS
    ): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
        val keyBytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(keyBytes, "AES")
    }
}
