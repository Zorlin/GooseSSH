package com.goosessh.app.data

/**
 * Credential material as stored on disk.
 *
 * Keeping "unreadable ciphertext" distinct from "absent" is important: if the
 * Keystore key is temporarily unavailable (or the ciphertext is malformed), a
 * later unrelated save must write the original ciphertext back untouched instead
 * of replacing it with an empty value.
 */
sealed interface Secret {
    data object Absent : Secret
    data class Available(val value: String) : Secret
    data class Unreadable(val ciphertext: String) : Secret
    data class BiometricLocked(val ciphertext: String) : Secret
    data class DeviceBound(val alias: String) : Secret
}

val Secret.plaintext: String
    get() = (this as? Secret.Available)?.value.orEmpty()

val Secret.isConfigured: Boolean
    get() = (this is Secret.Available && value.isNotEmpty()) ||
        this is Secret.BiometricLocked ||
        this is Secret.DeviceBound

val Secret.isUnreadable: Boolean
    get() = this is Secret.Unreadable

val Secret.isBiometricLocked: Boolean
    get() = this is Secret.BiometricLocked

val Secret.isDeviceBound: Boolean
    get() = this is Secret.DeviceBound

/**
 * Resolves an edited form field back into a secret. An unreadable stored value
 * is preserved when the user leaves the replacement field blank.
 */
fun mergeEditedSecret(original: Secret, input: String): Secret = when {
    input.isNotEmpty() -> Secret.Available(input)
    original is Secret.Unreadable -> original
    original is Secret.BiometricLocked -> original
    original is Secret.DeviceBound -> original
    else -> Secret.Absent
}
