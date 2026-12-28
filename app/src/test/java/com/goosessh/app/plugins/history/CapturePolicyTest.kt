package com.goosessh.app.plugins.history

import com.goosessh.app.plugins.PluginSessionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePolicyTest {
    private val session = PluginSessionInfo(
        sessionId = "session-1",
        hostConnectionId = "host-prod",
        hostNickname = "Production",
        host = "prod.example.com",
        port = 22,
    )

    @Test
    fun captureIsFailClosedBeforeAuthentication() {
        val policy = CapturePolicy()
        val status = policy.status(session)
        assertFalse(status.recording)
        assertEquals(setOf(CapturePauseReason.NOT_AUTHENTICATED), status.reasons)

        policy.onSessionAuthenticated(session.sessionId)
        assertTrue(policy.isRecording(session))
        assertEquals(CaptureStatus(true, emptySet()), policy.status(session))
    }

    @Test
    fun echoDisabledAndInteractiveSecretPromptSuppressCapture() {
        val policy = CapturePolicy()
        policy.onSessionAuthenticated(session.sessionId)
        policy.setEchoDisabled(session.sessionId, true)
        assertEquals(setOf(CapturePauseReason.ECHO_DISABLED), policy.status(session).reasons)
        policy.setEchoDisabled(session.sessionId, false)
        assertTrue(policy.isRecording(session))

        policy.setInteractiveSecretPrompt(session.sessionId, true)
        assertEquals(setOf(CapturePauseReason.INTERACTIVE_SECRET_PROMPT), policy.status(session).reasons)
        policy.setInteractiveSecretPrompt(session.sessionId, false)
        assertTrue(policy.isRecording(session))
    }

    @Test
    fun manualPauseDisabledCaptureAndHostOptOutPauseWithReasons() {
        val policy = CapturePolicy()
        policy.onSessionAuthenticated(session.sessionId)
        policy.manualPaused = true
        assertEquals(setOf(CapturePauseReason.MANUAL_PAUSE), policy.status(session).reasons)
        policy.manualPaused = false
        policy.captureEnabled = false
        assertEquals(setOf(CapturePauseReason.CAPTURE_DISABLED), policy.status(session).reasons)
        policy.captureEnabled = true
        policy.optedOutHostIds = setOf("host-prod")
        assertEquals(setOf(CapturePauseReason.HOST_OPT_OUT), policy.status(session).reasons)
        policy.optedOutHostIds = emptySet()
        assertTrue(policy.isRecording(session))
    }

    @Test
    fun disconnectClearsSessionState() {
        val policy = CapturePolicy()
        policy.onSessionAuthenticated(session.sessionId)
        policy.setEchoDisabled(session.sessionId, true)
        policy.onSessionDisconnected(session.sessionId)
        assertEquals(setOf(CapturePauseReason.NOT_AUTHENTICATED), policy.status(session).reasons)
        policy.onSessionAuthenticated(session.sessionId)
        assertTrue(policy.isRecording(session))
    }
}
