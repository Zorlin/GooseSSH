package com.goosessh.app.plugins.history

import com.goosessh.app.plugins.PluginSessionInfo

/**
 * Per-session input/output-to-history pipeline. Capture is fail-closed before
 * authentication, suppresses recognised interactive secret prompts and echo-off
 * sessions, reconstructs local line editing, redacts secrets, and persists
 * completed commands with stable per-session ids.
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
        var outputTail: StringBuilder = StringBuilder(),
        var secretPromptActive: Boolean = false,
        var echoDisabled: Boolean = false,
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
        state.outputTail.append(String(bytes, Charsets.UTF_8))
        if (state.outputTail.length > OUTPUT_TAIL_LIMIT) {
            state.outputTail.delete(0, state.outputTail.length - OUTPUT_TAIL_LIMIT)
        }
        if (!state.secretPromptActive && looksLikeSecretPrompt(state.outputTail.toString())) {
            state.secretPromptActive = true
            policy.setInteractiveSecretPrompt(session.sessionId, true)
            state.editor.reset()
            state.startedAt = null
        }
    }

    fun onInput(session: PluginSessionInfo, bytes: ByteArray) {
        val state = sessions.getOrPut(session.sessionId) { SessionState(session) }
        if (state.secretPromptActive) {
            if (bytes.any { it == 0x0D.toByte() || it == 0x0A.toByte() }) {
                state.secretPromptActive = false
                policy.setInteractiveSecretPrompt(session.sessionId, false)
                state.editor.reset()
                state.startedAt = null
            }
            return
        }
        if (state.echoDisabled) {
            val commands = state.editor.feed(bytes)
            if (commands.any { isEchoOnCommand(it) }) {
                state.echoDisabled = false
                policy.setEchoDisabled(session.sessionId, false)
                state.editor.reset()
                state.startedAt = null
            }
            return
        }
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
            val echoMode = sttyEchoMode(command)
            if (echoMode == false) {
                state.echoDisabled = true
                policy.setEchoDisabled(session.sessionId, true)
                state.editor.reset()
                break
            }
            if (isReadSecretCommand(command)) {
                state.secretPromptActive = true
                policy.setInteractiveSecretPrompt(session.sessionId, true)
                state.editor.reset()
                break
            }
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
        sessions[sessionId]?.echoDisabled = disabled
        if (disabled) resetDraft(sessionId)
    }

    fun setInteractiveSecretPrompt(sessionId: String, active: Boolean) {
        policy.setInteractiveSecretPrompt(sessionId, active)
        sessions[sessionId]?.secretPromptActive = active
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

    private fun looksLikeSecretPrompt(tail: String): Boolean {
        val cleaned = ANSI_ESCAPE.replace(tail, "")
        val lastLine = cleaned.substringAfterLast('\n').trim()
        // Match any prompt line that mentions a secret word and ends with a colon.
        // This catches variants such as "wings@ember's password:", "New password:",
        // "Password for 'https://host':" and custom host prompts, not just a fixed
        // phrase at the start of the line.
        return lastLine.endsWith(":") && SECRET_WORD.containsMatchIn(lastLine)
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
        const val OUTPUT_TAIL_LIMIT = 2048
        val ANSI_ESCAPE = Regex("\\u001B\\[[0-?]*[ -/]*[@-~]")
        val SECRET_WORD = Regex("(?i)\\b(?:password|passphrase|pin|passcode)\\b")
    }
}
