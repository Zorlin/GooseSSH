package com.goosessh.app.plugins.history

import com.goosessh.app.plugins.PluginSessionInfo

enum class CapturePauseReason(val label: String) {
    NOT_AUTHENTICATED("not authenticated"),
    ECHO_DISABLED("terminal echo disabled"),
    INTERACTIVE_SECRET_PROMPT("interactive secret prompt"),
    MANUAL_PAUSE("capture paused"),
    CAPTURE_DISABLED("capture disabled"),
    HOST_OPT_OUT("host opted out"),
}

data class CaptureStatus(
    val recording: Boolean,
    val reasons: Set<CapturePauseReason>,
)

/**
 * Fail-closed capture gate. Sessions start paused until authenticated; explicit
 * safety signals (echo disabled / interactive secret prompt), manual pause,
 * plugin capture disable and per-host opt-out all suppress recording.
 */
class CapturePolicy {
    private val authenticatedSessions = mutableSetOf<String>()
    private val echoDisabledSessions = mutableSetOf<String>()
    private val secretPromptSessions = mutableSetOf<String>()

    var captureEnabled: Boolean = true
    var manualPaused: Boolean = false
    var optedOutHostIds: Set<String> = emptySet()

    fun onSessionAuthenticated(sessionId: String) {
        authenticatedSessions += sessionId
    }

    fun onSessionDisconnected(sessionId: String) {
        authenticatedSessions -= sessionId
        echoDisabledSessions -= sessionId
        secretPromptSessions -= sessionId
    }

    fun setEchoDisabled(sessionId: String, disabled: Boolean) {
        if (disabled) echoDisabledSessions += sessionId else echoDisabledSessions -= sessionId
    }

    fun setInteractiveSecretPrompt(sessionId: String, active: Boolean) {
        if (active) secretPromptSessions += sessionId else secretPromptSessions -= sessionId
    }

    fun status(session: PluginSessionInfo): CaptureStatus {
        val reasons = linkedSetOf<CapturePauseReason>()
        if (!captureEnabled) reasons += CapturePauseReason.CAPTURE_DISABLED
        if (session.sessionId !in authenticatedSessions) reasons += CapturePauseReason.NOT_AUTHENTICATED
        if (session.sessionId in echoDisabledSessions) reasons += CapturePauseReason.ECHO_DISABLED
        if (session.sessionId in secretPromptSessions) reasons += CapturePauseReason.INTERACTIVE_SECRET_PROMPT
        if (manualPaused) reasons += CapturePauseReason.MANUAL_PAUSE
        val hostKey = session.hostConnectionId ?: session.host
        if (hostKey in optedOutHostIds) reasons += CapturePauseReason.HOST_OPT_OUT
        return CaptureStatus(recording = reasons.isEmpty(), reasons = reasons)
    }

    fun isRecording(session: PluginSessionInfo): Boolean = status(session).recording
}
