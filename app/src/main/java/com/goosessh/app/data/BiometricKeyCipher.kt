package com.goosessh.app.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class BiometricAuthException(message: String) : Exception(message)

/**
 * Wraps private keys with an Android Keystore AES-GCM key that requires a strong
 * biometric authentication for every encrypt/decrypt operation. Ciphertexts are
 * stored as "bio1:<base64(iv)>:<base64(ciphertext)>".
 */
class BiometricKeyCipher {
    fun isAvailable(context: Context): Boolean = runCatching {
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)

    suspend fun encrypt(activity: FragmentActivity, plaintext: String): Result<String> = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(activity))
        val authed = authenticate(
            activity = activity,
            cipher = cipher,
            title = "Protect private key",
            subtitle = "Confirm biometrics to lock this key",
        )
        val encrypted = authed.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        "bio1:${Base64.encodeToString(authed.iv, Base64.NO_WRAP)}:${
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
        }"
    }

    suspend fun decrypt(activity: FragmentActivity, ciphertext: String): Result<String> = runCatching {
        if (!ciphertext.startsWith("bio1:")) error("Not a biometric-protected key")
        val parts = ciphertext.split(':', limit = 3)
        if (parts.size != 3) error("Malformed biometric-protected key")
        val iv = Base64.decode(parts[1], Base64.NO_WRAP)
        val encrypted = Base64.decode(parts[2], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(activity), GCMParameterSpec(128, iv))
        val authed = authenticate(
            activity = activity,
            cipher = cipher,
            title = "Unlock private key",
            subtitle = "Confirm biometrics to use this key",
        )
        String(authed.doFinal(encrypted), Charsets.UTF_8)
    }

    private suspend fun authenticate(
        activity: FragmentActivity,
        cipher: Cipher,
        title: String,
        subtitle: String,
    ): Cipher = suspendCancellableCoroutine { continuation ->
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (!continuation.isActive) return
                    val authed = result.cryptoObject?.cipher
                    if (authed != null) {
                        continuation.resume(authed)
                    } else {
                        continuation.resumeWithException(
                            BiometricAuthException("Biometric authentication returned no cipher"),
                        )
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(BiometricAuthException(errString.toString()))
                    }
                }

                override fun onAuthenticationFailed() {
                    // Keep the prompt open for retry.
                }
            },
        )
        continuation.invokeOnCancellation {
            runCatching { prompt.cancelAuthentication() }
        }
        try {
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButtonText("Cancel")
                .build()
            prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        } catch (e: Exception) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }
    }

    private fun getOrCreateKey(context: Context): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val strongBoxAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        if (strongBoxAvailable) {
            val strongBoxKey = runCatching { generateKey(strongBox = true) }.getOrNull()
            if (strongBoxKey != null) return strongBoxKey
        }
        return generateKey(strongBox = false)
    }

    private fun generateKey(strongBox: Boolean): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
        }
        generator.init(builder.build())
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "goosessh.biometric.privatekey.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
