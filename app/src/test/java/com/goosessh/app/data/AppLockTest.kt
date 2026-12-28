package com.goosessh.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    @Test
    fun pinHashRoundTripAndRejectsWrongPin() {
        val hash = PinHasher.create("1234")
        assertTrue(PinHasher.verify("1234", hash))
        assertFalse(PinHasher.verify("0000", hash))
        assertFalse(PinHasher.verify("1234", ""))
        assertFalse(PinHasher.verify("1234", "garbage"))
        assertFalse(hash.contains("1234"))
    }

    @Test
    fun fiveFailedAttemptsTriggerLockout() {
        val hash = PinHasher.create("1234")
        var now = 1_000L
        val policy = PinLockPolicy(clock = { now })
        repeat(4) { index ->
            val result = policy.attempt("0000", hash)
            assertEquals(PinAttemptResult.Failure(4 - index), result)
        }
        assertEquals(PinAttemptResult.LockedOut(30_000L), policy.attempt("0000", hash))
        // Correct PIN during lockout is still refused.
        now += 20_000L
        assertEquals(PinAttemptResult.LockedOut(10_000L), policy.attempt("1234", hash))
        now += 10_000L
        assertEquals(PinAttemptResult.Success, policy.attempt("1234", hash))
    }

    @Test
    fun lockManagerHonorsTimeoutAndInitialState() {
        var now = 0L
        val manager = AppLockManager(clock = { now })
        manager.syncEnabled(true)
        assertTrue(manager.locked.value)

        manager.unlock()
        assertFalse(manager.locked.value)

        val settings = AppSettings(appLockEnabled = true, lockAfterMinutes = 5)
        manager.onBackground()
        now += 4 * 60_000L
        manager.onForeground(settings)
        assertFalse(manager.locked.value)

        manager.onBackground()
        now += 5 * 60_000L
        manager.onForeground(settings)
        assertTrue(manager.locked.value)

        manager.onForeground(AppSettings(appLockEnabled = false))
        assertFalse(manager.locked.value)
    }

    @Test
    fun immediateTimeoutLocksOnNextForeground() {
        var now = 0L
        val manager = AppLockManager(clock = { now })
        manager.syncEnabled(false)
        manager.unlock()
        manager.onBackground()
        manager.onForeground(AppSettings(appLockEnabled = true, lockAfterMinutes = 0))
        assertTrue(manager.locked.value)
    }
}
