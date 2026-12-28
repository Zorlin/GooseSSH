package com.goosessh.app.plugins.history

import com.goosessh.app.plugins.PluginSessionInfo

/**
 * Per-session input-to-history pipeline. Input is observed before authentication
 * is ignored (fail-closed); otherwise raw keystrokes are reconstructed into
 * completed commands, redacted, and persisted with stable per-session ids.
 */
class HistoryCaptureService(
    private val repository: HistoryRepository,
    val policy: CapturePolicy,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class SessionState(
        val session: PluginSessionInfo,
        val editor: HistoryLineEditor = HistoryLineEditor(),
        var sequence: Long = 0L,
        var startedAt: Long? = null,
    )

    private val sessions = mutableMapOf<String, SessionState>()

    fun onSessionAuthenticated(session: PluginSessionInfo) {
        policy.onSessionAuthenticated(session.sessionId)
        sessions[session.sessionId] = SessionState(session)
    }

    fun onSessionDisconnected(sessionId: String) {
        policy.onSessionDisconnected(sessionId)
        sessions.remove(sessionId)
    }

    fun onInput(session: PluginSessionInfo, bytes: ByteArray) {
        val state = sessions.getOrPut(session.sessionId) { SessionState(session) }
        if (!policy.isRecording(session)) {
            state.editor.reset()
            state.startedAt = null
            return
        }
        if (state.editor.lineText.isEmpty()) {
            state.startedAt = clock()
        }
        val commands = state.editor.feed(bytes)
        for (command in commands) {
            val now = clock()
            val redaction = SecretRedactor.redact(command)
            val sequence = ++state.sequence
            repository.add(
                HistoryRecord(
                    id = HistoryIds.stableId(session.sessionId, sequence),
                    sessionId = session.sessionId,
                    hostConnectionId = session.hostConnectionId,
                    hostLabelNickname = session.hostNickname,
                    command = redaction.command,
                    cwd = null,
                    exitCode = null,
                    startedAt = state.startedAt ?: now,
                    endedAt = now,
                    source = HistorySource.TERMINAL,
                    redacted = redaction.redacted,
                ),
            )
            state.startedAt = null
        }
    }

    fun setCaptureEnabled(enabled: Boolean) {
        policy.captureEnabled = enabled
        if (!enabled) resetDrafts()
    }

    fun setManualPaused(paused: Boolean) {
        policy.manualPaused = paused
        if (paused) resetDrafts()
    }

    fun setHostOptedOut(hostId: String, optedOut: Boolean) {
        policy.optedOutHostIds = if (optedOut) {
            policy.optedOutHostIds + hostId
        } else {
            policy.optedOutHostIds - hostId
        }
        resetDrafts()
    }

    fun setEchoDisabled(sessionId: String, disabled: Boolean) {
        policy.setEchoDisabled(sessionId, disabled)
        if (disabled) resetDraft(sessionId)
    }

    fun setInteractiveSecretPrompt(sessionId: String, active: Boolean) {
        policy.setInteractiveSecretPrompt(sessionId, active)
        if (active) resetDraft(sessionId)
    }

    private fun resetDraft(sessionId: String) {
        sessions[sessionId]?.let {
            it.editor.reset()
            it.startedAt = null
        }
    }

    private fun resetDrafts() {
        sessions.values.forEach {
            it.editor.reset()
            it.startedAt = null
        }
    }
}
