package com.goosessh.app.plugins.history

import com.goosessh.app.data.SecretCipher
import com.goosessh.app.data.SecretCodec
import com.goosessh.app.plugins.GoosePlugin
import com.goosessh.app.plugins.OscEventInterceptor
import com.goosessh.app.plugins.PluginCapability
import com.goosessh.app.plugins.PluginContext
import com.goosessh.app.plugins.PluginHostInfo
import com.goosessh.app.plugins.PluginManifest
import com.goosessh.app.plugins.PluginScreen
import com.goosessh.app.plugins.PluginSessionInfo
import com.goosessh.app.plugins.PluginSettingsSection
import com.goosessh.app.plugins.PluginStorage
import com.goosessh.app.plugins.PluginTerminalAction
import com.goosessh.app.plugins.SessionLifecycleListener
import com.goosessh.app.plugins.TerminalInputObserver
import com.goosessh.app.plugins.TerminalOutputObserver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class HistoryPlugin(
    private val codec: SecretCodec = SecretCipher(),
    private val repositoryFactory: (PluginStorage, SecretCodec) -> HistoryRepository = { storage, secretCodec ->
        HistoryRepository(SqliteHistoryStore(storage.databaseFile("history.db")), secretCodec)
    },
) : GoosePlugin {
    override val id = ID
    override val manifest = PluginManifest(
        id = ID,
        displayName = "Command History",
        version = "1.0.0",
        description = "Atuin-style local command recall across hosts, with redaction and per-host opt-out.",
        capabilities = setOf(
            PluginCapability.PLUGIN_STORAGE,
            PluginCapability.TERMINAL_INPUT_OBSERVE,
            PluginCapability.TERMINAL_OUTPUT_OBSERVE,
            PluginCapability.SESSION_LIFECYCLE,
            PluginCapability.UI_TERMINAL_ACTION,
            PluginCapability.UI_SETTINGS_SECTION,
            PluginCapability.UI_SCREEN,
        ),
    )

    private var context: PluginContext? = null
    private var repository: HistoryRepository? = null
    private var capture: HistoryCaptureService? = null
    private var policy: CapturePolicy? = null
    private var settingsFile: File? = null
    private var settings = HistorySettings()
    private val sessions = mutableMapOf<String, PluginSessionInfo>()

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    private val _lastSessionId = MutableStateFlow<String?>(null)
    val lastSessionId: StateFlow<String?> = _lastSessionId.asStateFlow()

    override fun onEnable(context: PluginContext) {
        this.context = context
        val storage = context.storage
        val file = storage.file("settings.json")
        settingsFile = file
        settings = HistorySettingsStore.load(file)

        val policy = CapturePolicy().apply {
            captureEnabled = settings.captureEnabled
            manualPaused = settings.manualPaused
            optedOutHostIds = settings.optedOutHostIds
        }
        val repository = repositoryFactory(storage, codec)
        runCatching { repository.sanitizeStored() }
        val capture = HistoryCaptureService(repository, policy)
        this.policy = policy
        this.repository = repository
        this.capture = capture
        sessions.clear()

        context.observeTerminalInput(object : TerminalInputObserver {
            override fun onTerminalInput(session: PluginSessionInfo, bytes: ByteArray) {
                rememberSession(session)
                capture.onInput(session, bytes)
                bumpRevision()
            }
        })
        context.observeTerminalOutput(object : TerminalOutputObserver {
            override fun onTerminalOutput(session: PluginSessionInfo, bytes: ByteArray) {
                rememberSession(session)
                capture.onOutput(session, bytes)
                bumpRevision()
            }
        })
        context.addSessionLifecycleListener(object : SessionLifecycleListener {
            override fun onSessionAuthenticated(session: PluginSessionInfo) {
                rememberSession(session)
                capture.onSessionAuthenticated(session)
                bumpRevision()
            }

            override fun onSessionConnected(session: PluginSessionInfo) {
                rememberSession(session)
                bumpRevision()
            }

            override fun onSessionDisconnected(session: PluginSessionInfo, reason: String?) {
                capture.onSessionDisconnected(session.sessionId)
                bumpRevision()
            }
        })
        context.addTerminalAction(
            PluginTerminalAction(
                id = "open-history",
                label = "History",
                onInvoke = { context.openScreen(SCREEN_ID) },
            ),
        )
        context.addSettingsSection(
            PluginSettingsSection(
                id = "history-settings",
                title = "Command history",
            ) {
                HistorySettingsSection(this)
            },
        )
        context.addScreen(
            PluginScreen(
                id = SCREEN_ID,
                title = "Command history",
            ) {
                HistoryScreen(this)
            },
        )
        bumpRevision()
    }

    override fun onDisable() {
        context = null
        repository = null
        capture = null
        policy = null
        settingsFile = null
        sessions.clear()
        bumpRevision()
    }

    private fun rememberSession(session: PluginSessionInfo) {
        sessions[session.sessionId] = session
        _lastSessionId.value = session.sessionId
    }

    private fun bumpRevision() {
        _revision.value = _revision.value + 1
    }

    fun settingsSnapshot(): HistorySettings = settings

    fun knownHosts(): List<PluginHostInfo> = runCatching { context?.knownHosts().orEmpty() }.getOrDefault(emptyList())

    fun records(query: String, hostFilter: String?, failedOnly: Boolean = false): List<HistoryRecord> =
        runCatching { repository?.search(query, hostFilter, failedOnly).orEmpty() }.getOrDefault(emptyList())

    fun statusForActiveSession(): CaptureStatus? {
        val policy = policy ?: return null
        val sessionId = _lastSessionId.value ?: return null
        val session = sessions[sessionId] ?: return null
        return policy.status(session)
    }

    fun activeSessionLabel(): String? {
        val sessionId = _lastSessionId.value ?: return null
        val session = sessions[sessionId] ?: return null
        return session.hostNickname.ifBlank { session.host }
    }

    fun setCaptureEnabled(enabled: Boolean) {
        settings = settings.copy(captureEnabled = enabled)
        capture?.setCaptureEnabled(enabled)
        persistSettings()
        bumpRevision()
    }

    fun setManualPaused(paused: Boolean) {
        settings = settings.copy(manualPaused = paused)
        capture?.setManualPaused(paused)
        persistSettings()
        bumpRevision()
    }

    fun setHostOptedOut(hostId: String, optedOut: Boolean) {
        val updated = if (optedOut) settings.optedOutHostIds + hostId else settings.optedOutHostIds - hostId
        settings = settings.copy(optedOutHostIds = updated)
        capture?.setHostOptedOut(hostId, optedOut)
        persistSettings()
        bumpRevision()
    }

    private fun persistSettings() {
        val file = settingsFile ?: return
        runCatching { HistorySettingsStore.save(file, settings) }
    }

    fun sanitizePreview(): HistorySanitizePreview =
        runCatching { repository?.sanitizePreview() }.getOrNull() ?: HistorySanitizePreview(emptyList(), 0)

    fun exportJson(): String = repository?.exportJson(sanitize = true)
        ?: throw IllegalStateException("History plugin is not enabled")

    fun importJson(json: String): HistoryImportResult {
        val result = repository?.importJson(json)
            ?: throw IllegalStateException("History plugin is not enabled")
        bumpRevision()
        return result
    }

    fun clearHistory() {
        repository?.clear()
        bumpRevision()
    }

    fun openHistoryScreen() {
        context?.openScreen(SCREEN_ID)
    }

    fun insertIntoTarget(command: String, execute: Boolean): Boolean {
        val activeContext = context ?: return false
        val sessionId = _lastSessionId.value ?: return false
        val bytes = if (execute) (command + "\r").toByteArray(Charsets.UTF_8) else command.toByteArray(Charsets.UTF_8)
        return activeContext.sendTerminalInput(sessionId, bytes)
    }

    private companion object {
        const val ID = "com.goosessh.history"
        const val SCREEN_ID = "history"
    }
}
