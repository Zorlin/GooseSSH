package com.goosessh.app.ssh

internal const val HANDSHAKE_TIMEOUT_MS = 30_000L

/**
 * Tracks active SSH handshake time while excluding periods where the user has a
 * host-key/auth prompt open. Keeps [timeoutMs] finite without punishing slow humans.
 */
internal class HandshakeTimer(private val timeoutMs: Long = HANDSHAKE_TIMEOUT_MS) {
    init {
        require(timeoutMs > 0) { "timeoutMs must be positive" }
    }

    private var elapsedActiveMs = 0L

    val timedOut: Boolean get() = elapsedActiveMs >= timeoutMs
    val remainingMs: Long get() = (timeoutMs - elapsedActiveMs).coerceAtLeast(0L)

    /** Charges [elapsedMs] only when [paused] is false. Returns true while still within budget. */
    fun advance(elapsedMs: Long, paused: Boolean): Boolean {
        if (!paused && elapsedMs > 0L) {
            elapsedActiveMs += elapsedMs
        }
        return elapsedActiveMs < timeoutMs
    }
}
