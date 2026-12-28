package com.goosessh.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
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

    @Test
    fun lockNowOnlyLocksWhenEnabled() {
        val manager = AppLockManager()
        manager.syncEnabled(false)
        manager.lockNow()
        assertFalse(manager.locked.value)

        manager.syncEnabled(true)
        manager.unlock()
        manager.lockNow()
        assertTrue(manager.locked.value)

        manager.syncEnabled(false)
        assertFalse(manager.locked.value)
    }
}
