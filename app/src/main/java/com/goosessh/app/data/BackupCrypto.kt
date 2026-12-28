package com.goosessh.app.data

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupFormatException(message: String) : Exception(message)

/**
 * Passphrase-based encrypted backup envelope. Uses PBKDF2-HMAC-SHA256 and AES-256-GCM.
 * This is independent of Android Keystore so backups can be restored on another device.
 */
object BackupCrypto {
    const val FORMAT = "goosessh-backup"
    const val VERSION = 1
    const val KDF = "pbkdf2-sha256"
    const val ITERATIONS = 210_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun encrypt(passphrase: CharArray, plaintext: String, iterations: Int = ITERATIONS): String {
        require(passphrase.isNotEmpty()) { "Backup passphrase must not be empty" }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val key = deriveKey(passphrase, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return JSONObject().apply {
            put("format", FORMAT)
            put("version", VERSION)
            put("kdf", KDF)
            put("iterations", iterations)
            put("salt", encode(salt))
            put("iv", encode(iv))
            put("ciphertext", encode(ciphertext))
        }.toString(2)
    }

    fun decrypt(passphrase: CharArray, envelope: String): String {
        if (passphrase.isEmpty()) throw BackupFormatException("Backup passphrase must not be empty")
        val root = runCatching { JSONObject(envelope) }.getOrElse {
            throw BackupFormatException("Not a GooseSSH backup file")
        }
        if (root.optString("format") != FORMAT) throw BackupFormatException("Unsupported backup format")
        if (root.optInt("version", -1) != VERSION) throw BackupFormatException("Unsupported backup version")
        if (root.optString("kdf") != KDF) throw BackupFormatException("Unsupported backup KDF")
        val iterations = root.optInt("iterations", 0)
        if (iterations !in 10_000..2_000_000) throw BackupFormatException("Invalid backup KDF parameters")
        return try {
            val salt = decode(root.getString("salt"))
            val iv = decode(root.getString("iv"))
            val ciphertext = decode(root.getString("ciphertext"))
            val key = deriveKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: BackupFormatException) {
            throw e
        } catch (_: Exception) {
            throw BackupFormatException("Wrong passphrase or corrupted backup")
        }
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun decode(value: String): ByteArray = Base64.getDecoder().decode(value)
}
