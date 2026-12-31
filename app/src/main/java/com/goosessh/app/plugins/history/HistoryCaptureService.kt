package com.goosessh.app.plugins.history

import com.goosessh.app.plugins.PluginSessionInfo

/**
 * Per-session input/output-to-history pipeline. Capture is fail-closed before
 * authentication, reconstructs local line editing, only records submitted lines
 * whose input was echoed back by the remote terminal (so echo-disabled secret
 * prompts are discarded even with unknown wording), redacts secrets, and
 * persists completed commands with stable per-session ids.
 */
class HistoryCaptureService(
    private val repository: HistoryRepository,
    val policy: CapturePolicy,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class PendingCommand(
        val command: String,
        val startedAt: Long,
        val endedAt: Long,
    )

    private class SessionState(
        val session: PluginSessionInfo,
        val editor: HistoryLineEditor = HistoryLineEditor(),
        var sequence: Long = 0L,
        var startedAt: Long? = null,
        var secretPromptActive: Boolean = false,
        var echoDisabled: Boolean = false,
        var lineActive: Boolean = false,
        val lineEcho: StringBuilder = StringBuilder(),
        val pending: ArrayDeque<PendingCommand> = ArrayDeque(),
        val verificationBuffer: StringBuilder = StringBuilder(),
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

    fun onOutput(session: PluginSessionInfo, bytes: ByteArray) {
        val state = sessions[session.sessionId] ?: return
        val text = String(bytes, Charsets.UTF_8)
        if (state.pending.isNotEmpty()) {
            state.verificationBuffer.append(text)
            resolvePending(state)
            if (state.pending.isEmpty() && state.verificationBuffer.isNotEmpty()) {
                if (state.lineActive) state.lineEcho.append(state.verificationBuffer)
                state.verificationBuffer.clear()
            }
        } else if (state.lineActive) {
            state.lineEcho.append(text)
        }
    }

    fun onInput(session: PluginSessionInfo, bytes: ByteArray) {
        val state = sessions.getOrPut(session.sessionId) { SessionState(session) }
        if (state.secretPromptActive) {
            if (bytes.any { it == 0x0D.toByte() || it == 0x0A.toByte() }) {
                state.secretPromptActive = false
                policy.setInteractiveSecretPrompt(session.sessionId, false)
                resetLine(state)
            }
            return
        }
        if (state.echoDisabled) {
            val commands = state.editor.feed(bytes)
            if (commands.any { isEchoOnCommand(it) }) {
                state.echoDisabled = false
                policy.setEchoDisabled(session.sessionId, false)
                resetLine(state)
            }
            return
        }
        if (!policy.isRecording(session)) {
            resetLine(state)
            return
        }
        if (!state.lineActive) {
            state.lineEcho.clear()
            state.lineActive = true
        }
        if (state.editor.lineText.isEmpty()) {
            state.startedAt = clock()
        }
        val commands = state.editor.feed(bytes)
        if (commands.isNotEmpty()) {
            queueCommands(state, commands)
        }
        state.lineActive = state.editor.lineText.isNotEmpty()
    }

    fun setCaptureEnabled(enabled: Boolean) {
        policy.captureEnabled = enabled
        if (!enabled) resetCaptureStates()
    }

    fun setManualPaused(paused: Boolean) {
        policy.manualPaused = paused
        if (paused) resetCaptureStates()
    }

    fun setHostOptedOut(hostId: String, optedOut: Boolean) {
        policy.optedOutHostIds = if (optedOut) {
            policy.optedOutHostIds + hostId
        } else {
            policy.optedOutHostIds - hostId
        }
        if (optedOut) {
            sessions.values
                .filter { (it.session.hostConnectionId ?: it.session.host) == hostId }
                .forEach(::resetCaptureState)
        } else {
            resetDrafts()
        }
    }

    fun setEchoDisabled(sessionId: String, disabled: Boolean) {
        policy.setEchoDisabled(sessionId, disabled)
        sessions[sessionId]?.echoDisabled = disabled
        if (disabled) sessions[sessionId]?.let(::resetCaptureState)
    }

    fun setInteractiveSecretPrompt(sessionId: String, active: Boolean) {
        policy.setInteractiveSecretPrompt(sessionId, active)
        sessions[sessionId]?.secretPromptActive = active
        if (active) sessions[sessionId]?.let(::resetCaptureState)
    }

    private fun queueCommands(state: SessionState, commands: List<String>) {
        val now = clock()
        if (state.pending.isEmpty()) {
            state.verificationBuffer.clear()
            state.verificationBuffer.append(state.lineEcho)
        }
        state.lineEcho.clear()
        for (command in commands) {
            val startedAt = state.startedAt ?: now
            state.pending.addLast(PendingCommand(command, startedAt, now))
            state.startedAt = null
            val echoMode = sttyEchoMode(command)
            if (echoMode == false) {
                state.echoDisabled = true
                policy.setEchoDisabled(state.session.sessionId, true)
                resetDraftFor(state)
                break
            }
            if (isReadSecretCommand(command)) {
                state.secretPromptActive = true
                policy.setInteractiveSecretPrompt(state.session.sessionId, true)
                resetDraftFor(state)
                break
            }
        }
    }

    private fun resolvePending(state: SessionState) {
        while (state.pending.isNotEmpty()) {
            val newline = state.verificationBuffer.indexOf("\n")
            if (newline < 0) break
            val echoedLine = state.verificationBuffer.substring(0, newline)
            state.verificationBuffer.delete(0, newline + 1)
            val pending = state.pending.removeFirst()
            if (wasEchoed(pending.command, echoedLine)) {
                persist(state, pending)
            }
        }
    }

    private fun wasEchoed(command: String, echoedLine: String): Boolean {
        val normalized = normalizeEchoLine(echoedLine).trimEnd()
        if (normalized == command) return true
        if (!normalized.endsWith(command)) return false
        val boundary = normalized.getOrNull(normalized.length - command.length - 1) ?: return true
        return boundary.isWhitespace() || boundary in "$#%>❯"
    }

    private fun normalizeEchoLine(raw: String): String {
        var cleaned = ANSI_ESCAPE.replace(raw, "")
        cleaned = OSC_ESCAPE.replace(cleaned, "")
        val output = StringBuilder()
        for (ch in cleaned) {
            when (ch) {
                '\b' -> if (output.isNotEmpty()) output.deleteCharAt(output.length - 1)
                '\r', '\n' -> Unit
                else -> if (ch == '\t' || ch.code >= 0x20) output.append(ch)
            }
        }
        return output.toString()
    }

    private fun persist(state: SessionState, pending: PendingCommand) {
        val redaction = SecretRedactor.redact(pending.command)
        val sequence = ++state.sequence
        repository.add(
            HistoryRecord(
                id = HistoryIds.stableId(state.session.sessionId, sequence),
                sessionId = state.session.sessionId,
                hostConnectionId = state.session.hostConnectionId,
                hostLabelNickname = state.session.hostNickname,
                command = redaction.command,
                cwd = null,
                exitCode = null,
                startedAt = pending.startedAt,
                endedAt = pending.endedAt,
                source = HistorySource.TERMINAL,
                redacted = redaction.redacted,
            ),
        )
    }

    private fun resetLine(state: SessionState) {
        state.editor.reset()
        state.startedAt = null
        state.lineEcho.clear()
        state.lineActive = false
    }

    private fun resetDraftFor(state: SessionState) {
        resetLine(state)
    }

    private fun resetCaptureState(state: SessionState) {
        resetLine(state)
        state.pending.clear()
        state.verificationBuffer.clear()
    }

    private fun resetCaptureStates() {
        sessions.values.forEach(::resetCaptureState)
    }

    private fun resetDrafts() {
        sessions.values.forEach(::resetLine)
    }

    private fun sttyEchoMode(command: String): Boolean? {
        if (!Regex("\\bstty\\b").containsMatchIn(command)) return null
        val tokens = command.trim().split(Regex("\\s+"))
        if ("-echo" in tokens) return false
        if ("echo" in tokens) return true
        return null
    }

    private fun isEchoOnCommand(command: String): Boolean = sttyEchoMode(command) == true

    private fun isReadSecretCommand(command: String): Boolean {
        val tokens = command.trim().split(Regex("\\s+"))
        if (tokens.firstOrNull() != "read") return false
        return tokens.any { token ->
            token.startsWith("-") && !token.startsWith("--") && token.length > 1 && 's' in token.drop(1)
        }
    }

    private companion object {
        val ANSI_ESCAPE = Regex("\\u001B\\[[0-?]*[ -/]*[@-~]")
        val OSC_ESCAPE = Regex("\\u001B\\][^\\u0007]*(?:\\u0007|\\u001B\\\\)")
    }
}
