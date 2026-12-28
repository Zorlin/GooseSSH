package com.goosessh.app.data

/**
 * Decides whether opening a connection needs the separate host biometric gate
 * prompt. When the connection also needs to decrypt a biometric-locked private
 * key right now, the key-unlock prompt itself satisfies the host gate so the
 * user is only asked for fingerprint/face once.
 */
object BiometricGatePolicy {
    fun needsSeparateHostGate(
        connectionRequiresBiometric: Boolean,
        identityPrivateKey: Secret?,
        keyAlreadyCached: Boolean,
    ): Boolean {
        if (!connectionRequiresBiometric) return false
        val keyMissingNow = identityPrivateKey is Secret.BiometricLocked && !keyAlreadyCached
        return !keyMissingNow
    }
}
