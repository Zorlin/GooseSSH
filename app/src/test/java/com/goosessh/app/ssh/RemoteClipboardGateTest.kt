package com.goosessh.app.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteClipboardGateTest {
    @Test
    fun defaultBlocksFirstRequestAndAsksOnce() {
        val gate = RemoteClipboardGate(initialAllowed = false)
        val first = gate.onRemoteCopy("secret")
        assertTrue(first is RemoteClipboardGateAction.Ask)
        assertEquals("secret", (first as RemoteClipboardGateAction.Ask).request.text)

        assertFalse(gate.allowed)
        assertEquals(RemoteClipboardGateAction.Ignore, gate.onRemoteCopy("later"))
    }

    @Test
    fun allowPermitsThisAndFutureWrites() {
        val gate = RemoteClipboardGate(initialAllowed = false)
        gate.onRemoteCopy("first")
        gate.allow()
        assertTrue(gate.allowed)
        assertEquals(
            RemoteClipboardGateAction.Copy("second"),
            gate.onRemoteCopy("second"),
        )
    }

    @Test
    fun initialAllowPassesWritesWithoutPrompt() {
        val gate = RemoteClipboardGate(initialAllowed = true)
        assertEquals(
            RemoteClipboardGateAction.Copy("yank"),
            gate.onRemoteCopy("yank"),
        )
    }
}
