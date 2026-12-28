package com.goosessh.app.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandshakeTimerTest {
    @Test
    fun pausedTimeIsNotCharged() {
        val timer = HandshakeTimer(timeoutMs = 100)
        assertTrue(timer.advance(elapsedMs = 500, paused = true))
        assertEquals(100, timer.remainingMs)

        assertTrue(timer.advance(elapsedMs = 60, paused = false))
        assertEquals(40, timer.remainingMs)

        assertFalse(timer.advance(elapsedMs = 40, paused = false))
        assertTrue(timer.timedOut)
        assertEquals(0, timer.remainingMs)
    }

    @Test
    fun activeTimeTimesOutWithoutPrompt() {
        val timer = HandshakeTimer(timeoutMs = 100)
        assertTrue(timer.advance(elapsedMs = 99, paused = false))
        assertFalse(timer.timedOut)
        assertFalse(timer.advance(elapsedMs = 1, paused = false))
        assertTrue(timer.timedOut)
    }
}
