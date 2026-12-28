package com.goosessh.app.sessions

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.goosessh.app.GooseApp
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.SessionSpec
import com.goosessh.app.ssh.TerminalSession
import com.goosessh.app.ui.terminal.TerminalPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Application-scoped owner of live SSH sessions. Sessions survive navigation and
 * (when backgrounded) keep running behind a foreground-service notification.
 */
class SessionManager(private val appContext: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _sessions = MutableStateFlow<Map<String, TerminalSession>>(emptyMap())
    val sessions: StateFlow<Map<String, TerminalSession>> = _sessions.asStateFlow()

    private val _backgrounded = MutableStateFlow<Set<String>>(emptySet())
    val backgrounded: StateFlow<Set<String>> = _backgrounded.asStateFlow()

    fun keyFor(spec: SessionSpec): String = spec.connectionId ?: spec.sessionKey

    fun getActive(key: String): TerminalSession? = _sessions.value[key]

    fun injectInput(sessionId: String, bytes: ByteArray): Boolean {
        val session = _sessions.value.values.firstOrNull {
            it.spec.sessionKey == sessionId || it.spec.connectionId == sessionId
        } ?: return false
        session.injectInput(bytes)
        return true
    }

    fun obtain(
        spec: SessionSpec,
        repository: AppRepository,
        palette: TerminalPalette,
        bellMode: Int,
        maxScrollbackLines: Int,
        replace: Boolean = false,
    ): TerminalSession {
        val key = keyFor(spec)
        val existing = _sessions.value[key]
        if (existing != null && !replace && !existing.isClosed) {
            return existing
        }
        existing?.close()
        val created = TerminalSession(
            context = appContext,
            repository = repository,
            spec = spec,
            palette = palette,
            initialBellMode = bellMode,
            maxScrollbackLines = maxScrollbackLines,
            pluginHost = (appContext.applicationContext as? GooseApp)?.plugins,
        )
        _sessions.update { it + (key to created) }
        scope.launch {
            created.status.collect { status ->
                if (status is com.goosessh.app.ssh.SessionStatus.Exited) {
                    if (key in _backgrounded.value) close(key)
                } else if (key in _backgrounded.value) {
                    refreshServiceNotification()
                }
            }
        }
        return created
    }

    fun close(key: String) {
        val session = _sessions.value[key]
        session?.close()
        _sessions.update { it - key }
        _backgrounded.update { it - key }
        refreshServiceState()
    }

    fun closeAll() {
        val existing = _sessions.value.values.toList()
        _sessions.value = emptyMap()
        _backgrounded.value = emptySet()
        existing.forEach { it.close() }
        refreshServiceState()
    }

    fun background(key: String) {
        val session = _sessions.value[key] ?: return
        session.setStatsPollingSuspended(true)
        _backgrounded.update { it + key }
        refreshServiceState()
    }

    fun foreground(key: String) {
        _sessions.value[key]?.setStatsPollingSuspended(false)
        if (key !in _backgrounded.value) return
        _backgrounded.update { it - key }
        refreshServiceState()
    }

    fun disconnect(key: String) {
        val session = _sessions.value[key] ?: return
        session.disconnect()
        _backgrounded.update { it - key }
        refreshServiceState()
    }

    fun snapshotBackgrounded(): List<Pair<String, TerminalSession>> {
        val sessionsSnapshot = _sessions.value
        return _backgrounded.value.mapNotNull { key ->
            sessionsSnapshot[key]?.let { key to it }
        }
    }

    private fun refreshServiceState() {
        val hasBackground = _backgrounded.value.isNotEmpty()
        val intent = Intent(appContext, SessionService::class.java)
        if (hasBackground) {
            ContextCompat.startForegroundService(appContext, intent)
        } else {
            appContext.stopService(intent)
        }
    }

    private fun refreshServiceNotification() {
        if (_backgrounded.value.isEmpty()) return
        ContextCompat.startForegroundService(appContext, Intent(appContext, SessionService::class.java))
    }
}
