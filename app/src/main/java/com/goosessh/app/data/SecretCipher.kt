package com.goosessh.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretCodec {
    fun encrypt(plain: String): String
    fun decrypt(value: String): Secret
}

/**
 * Encrypts credential material at rest with an AES-256-GCM key held in Android Keystore.
 * Values are encoded as "enc1:<base64(iv)>:<base64(ciphertext)>".
 */
class SecretCipher : SecretCodec {
    private val alias = "goosessh.secret.v1"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    override fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return "enc1:" +
            Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    override fun decrypt(value: String): Secret {
        if (value.isEmpty()) return Secret.Absent
        if (value.startsWith("bio1:")) return Secret.BiometricLocked(value)
        if (value.startsWith("dev1:")) return Secret.DeviceBound(value.removePrefix("dev1:"))
        if (!value.startsWith("enc1:")) return Secret.Available(value)
        return try {
            val parts = value.split(':', limit = 3)
            if (parts.size != 3) return Secret.Unreadable(value)
            val iv = Base64.decode(parts[1], Base64.NO_WRAP)
            val encrypted = Base64.decode(parts[2], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            Secret.Available(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        } catch (_: Exception) {
            // Preserve the original ciphertext rather than collapsing it to an empty
            // secret; the key may simply be temporarily unavailable, and a later save
            // must not erase the only copy of the credential.
            Secret.Unreadable(value)
        }
    }
}
