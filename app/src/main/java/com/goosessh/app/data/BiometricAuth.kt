package com.goosessh.app.data

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed interface BiometricPromptResult {
    data object Success : BiometricPromptResult
    data object Cancelled : BiometricPromptResult
    data class Failed(val message: String) : BiometricPromptResult
}

object BiometricAuth {
    fun isAvailable(context: Context): Boolean = runCatching {
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)

    fun enrollmentIntent(): Intent = Intent(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Settings.ACTION_BIOMETRIC_ENROLL
        } else {
            Settings.ACTION_SECURITY_SETTINGS
        },
    )

    suspend fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
    ): BiometricPromptResult = suspendCancellableCoroutine { continuation ->
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (continuation.isActive) continuation.resume(BiometricPromptResult.Success)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (!continuation.isActive) return
                    val cancelled = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    continuation.resume(
                        if (cancelled) {
                            BiometricPromptResult.Cancelled
                        } else {
                            BiometricPromptResult.Failed(errString.toString())
                        },
                    )
                }

                override fun onAuthenticationFailed() = Unit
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
            prompt.authenticate(info)
        } catch (e: Exception) {
            if (continuation.isActive) {
                continuation.resume(
                    BiometricPromptResult.Failed(e.message ?: "Biometric authentication unavailable"),
                )
            }
        }
    }
}
