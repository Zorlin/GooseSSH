package com.goosessh.app.data

enum class BiometricUnlockDuration(val label: String) {
    FIFTEEN_MINUTES("15 minutes"),
    UNTIL_CLOSED("Until GooseSSH closes"),
}

/**
 * In-memory cache of decrypted biometric-protected keys. Nothing here is persisted;
 * "Until GooseSSH closes" entries disappear with the app process.
 */
class BiometricUnlockCache(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class Entry(val privateKey: String, val expiresAtMs: Long?)

    private val entries = HashMap<String, Entry>()

    @Synchronized
    fun get(identityId: String): String? {
        val entry = entries[identityId] ?: return null
        val expiresAt = entry.expiresAtMs
        if (expiresAt != null && expiresAt <= clock()) {
            entries.remove(identityId)
            return null
        }
        return entry.privateKey
    }

    @Synchronized
    fun put(identityId: String, privateKey: String, duration: BiometricUnlockDuration) {
        val expiresAt = when (duration) {
            BiometricUnlockDuration.FIFTEEN_MINUTES -> clock() + FIFTEEN_MINUTES_MS
            BiometricUnlockDuration.UNTIL_CLOSED -> null
        }
        entries[identityId] = Entry(privateKey, expiresAt)
    }

    @Synchronized
    fun clear() = entries.clear()

    private companion object {
        const val FIFTEEN_MINUTES_MS = 15L * 60L * 1000L
    }
}
