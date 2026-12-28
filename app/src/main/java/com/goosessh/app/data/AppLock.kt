package com.goosessh.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object PinHasher {
    private const val PREFIX = "pbkdf2-sha256"
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16

    fun create(pin: String): String {
        require(pin.isNotEmpty()) { "PIN must not be empty" }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = derive(pin, salt, ITERATIONS)
        val encoder = Base64.getEncoder()
        return "$PREFIX:$ITERATIONS:${encoder.encodeToString(salt)}:${encoder.encodeToString(hash)}"
    }

    fun verify(pin: String, stored: String): Boolean {
        if (pin.isEmpty() || stored.isEmpty()) return false
        val parts = stored.split(':')
        if (parts.size != 4 || parts[0] != PREFIX) return false
        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations !in 10_000..1_000_000) return false
        return try {
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(parts[2])
            val expected = decoder.decode(parts[3])
            val actual = derive(pin, salt, iterations)
            MessageDigest.isEqual(actual, expected)
        } catch (_: Exception) {
            false
        }
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

sealed interface PinAttemptResult {
    data object Success : PinAttemptResult
    data class Failure(val attemptsLeft: Int) : PinAttemptResult
    data class LockedOut(val remainingMs: Long) : PinAttemptResult
}

class PinLockPolicy(
    private val maxAttempts: Int = 5,
    private val lockoutMs: Long = 30_000L,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var failedAttempts = 0
    private var lockoutUntilMs = 0L

    fun attempt(pin: String, storedHash: String): PinAttemptResult {
        val now = clock()
        if (now < lockoutUntilMs) {
            return PinAttemptResult.LockedOut(lockoutUntilMs - now)
        }
        if (PinHasher.verify(pin, storedHash)) {
            failedAttempts = 0
            lockoutUntilMs = 0L
            return PinAttemptResult.Success
        }
        failedAttempts++
        if (failedAttempts >= maxAttempts) {
            failedAttempts = 0
            lockoutUntilMs = now + lockoutMs
            return PinAttemptResult.LockedOut(lockoutMs)
        }
        return PinAttemptResult.Failure(maxAttempts - failedAttempts)
    }
}

class AppLockManager(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private var initialized = false
    private var enabled = false
    private var backgroundedAtMs: Long? = null

    fun syncEnabled(enabled: Boolean) {
        if (!initialized) {
            initialized = true
            this.enabled = enabled
            if (enabled) _locked.value = true
            return
        }
        this.enabled = enabled
        if (!enabled) {
            _locked.value = false
            backgroundedAtMs = null
        }
    }

    fun onBackground() {
        backgroundedAtMs = clock()
    }

    fun onForeground(settings: AppSettings) {
        syncEnabled(settings.appLockEnabled)
        if (!settings.appLockEnabled) {
            _locked.value = false
            backgroundedAtMs = null
            return
        }
        val since = backgroundedAtMs ?: return
        val timeoutMs = settings.lockAfterMinutes.coerceAtLeast(0) * 60_000L
        if (clock() - since >= timeoutMs) {
            _locked.value = true
        }
        backgroundedAtMs = null
    }

    fun lockNow() {
        if (enabled) _locked.value = true
    }

    fun unlock() {
        _locked.value = false
        backgroundedAtMs = null
    }
}
