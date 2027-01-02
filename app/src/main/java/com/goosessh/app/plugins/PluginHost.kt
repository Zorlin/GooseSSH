package com.goosessh.app.plugins

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PluginHost(
    private val environment: PluginEnvironment,
    private val stateStore: PluginStateStore,
    private val logger: PluginLogger = PluginLogger { message, throwable ->
        if (throwable == null) println(message) else println("$message: ${throwable.message}")
    },
) {
    private class Contributions {
        val inputObservers = mutableListOf<TerminalInputObserver>()
        val outputObservers = mutableListOf<TerminalOutputObserver>()
        val lifecycleListeners = mutableListOf<SessionLifecycleListener>()
        val actions = mutableListOf<PluginTerminalAction>()
        val settingsSections = mutableListOf<PluginSettingsSection>()
        val screens = mutableListOf<PluginScreen>()
    }

    private class Registration(
        val plugin: GoosePlugin,
        val manifest: PluginManifest,
        var enabled: Boolean = false,
        var context: PluginContext? = null,
        val contributions: Contributions = Contributions(),
    )

    private val registrations = LinkedHashMap<String, Registration>()
    private val oscClaims = mutableMapOf<Int, Pair<String, OscEventInterceptor>>()

    private val _uiState = MutableStateFlow(PluginUiState())
    val uiState: StateFlow<PluginUiState> = _uiState.asStateFlow()

    private val _screenRequests = MutableStateFlow<PluginScreenRequest?>(null)
    val screenRequests: StateFlow<PluginScreenRequest?> = _screenRequests.asStateFlow()

    @Volatile
    private var activeRegistrations: List<Registration> = emptyList()

    fun register(plugin: GoosePlugin, defaultEnabled: Boolean = true) {
        validateManifest(plugin)
        if (registrations.containsKey(plugin.id)) {
            throw PluginValidationException("Duplicate plugin id: ${plugin.id}")
        }
        val registration = Registration(plugin, plugin.manifest)
        registrations[plugin.id] = registration
        val enabled = stateStore.isEnabled(plugin.id) ?: defaultEnabled
        if (enabled) {
            registration.enabled = true
            if (!enableInternal(registration)) {
                registration.enabled = false
                stateStore.setEnabled(plugin.id, false)
            }
        }
        publishUiState()
    }

    fun unregister(pluginId: String) {
        val registration = registrations[pluginId] ?: return
        if (registration.enabled) {
            disableInternal(registration)
        }
        registrations.remove(pluginId)
        publishUiState()
    }

    fun isEnabled(pluginId: String): Boolean = registrations[pluginId]?.enabled == true

    /** Returns the resulting enabled state. */
    fun setEnabled(pluginId: String, enabled: Boolean): Boolean {
        val registration = registrations[pluginId] ?: return false
        if (registration.enabled == enabled) {
            publishUiState()
            return enabled
        }
        if (enabled) {
            registration.enabled = true
            if (!enableInternal(registration)) {
                registration.enabled = false
                cleanupPlugin(pluginId)
                stateStore.setEnabled(pluginId, false)
                publishUiState()
                return false
            }
            stateStore.setEnabled(pluginId, true)
            publishUiState()
            return true
        } else {
            registration.enabled = false
            disableInternal(registration)
            stateStore.setEnabled(pluginId, false)
            publishUiState()
            return false
        }
    }

    private fun validateManifest(plugin: GoosePlugin) {
        val manifest = plugin.manifest
        if (plugin.id != manifest.id) {
            throw PluginValidationException("Plugin id ${plugin.id} does not match manifest id ${manifest.id}")
        }
        if (!REVERSE_DNS_ID.matches(manifest.id)) {
            throw PluginValidationException("Plugin id must be reverse-DNS: ${manifest.id}")
        }
        if (manifest.displayName.isBlank()) {
            throw PluginValidationException("Plugin displayName must not be blank")
        }
        if (manifest.version.isBlank()) {
            throw PluginValidationException("Plugin version must not be blank")
        }
    }

    private fun enableInternal(registration: Registration): Boolean {
        val plugin = registration.plugin
        val context = PluginContext(plugin.id, registration.manifest, this, environment)
        registration.context = context
        return try {
            plugin.onEnable(context)
            true
        } catch (throwable: Throwable) {
            log("Plugin ${plugin.id} failed in onEnable", throwable)
            context.deactivate()
            registration.context = null
            cleanupPlugin(plugin.id)
            runCatching { plugin.onDisable() }
                .onFailure { log("Plugin ${plugin.id} failed in onDisable after enable failure", it) }
            false
        }
    }

    private fun disableInternal(registration: Registration) {
        val pluginId = registration.plugin.id
        cleanupPlugin(pluginId)
        registration.context?.deactivate()
        registration.context = null
        runCatching { registration.plugin.onDisable() }
            .onFailure { log("Plugin $pluginId failed in onDisable", it) }
    }

    private fun cleanupPlugin(pluginId: String) {
        val registration = registrations[pluginId] ?: return
        registration.contributions.inputObservers.clear()
        registration.contributions.outputObservers.clear()
        registration.contributions.lifecycleListeners.clear()
        registration.contributions.actions.clear()
        registration.contributions.settingsSections.clear()
        registration.contributions.screens.clear()
        val claimed = oscClaims.filterValues { it.first == pluginId }.keys
        claimed.forEach { oscClaims.remove(it) }
        publishUiState()
    }

    private fun log(message: String, throwable: Throwable? = null) {
        runCatching { logger.log(message, throwable) }
    }

    internal fun registerInputObserver(pluginId: String, observer: TerminalInputObserver) {
        activeRegistration(pluginId)?.contributions?.inputObservers?.add(observer)
    }

    internal fun registerOutputObserver(pluginId: String, observer: TerminalOutputObserver) {
        activeRegistration(pluginId)?.contributions?.outputObservers?.add(observer)
    }

    internal fun registerOscClaim(pluginId: String, number: Int, interceptor: OscEventInterceptor) {
        activeRegistration(pluginId) ?: return
        val existing = oscClaims[number]
        if (existing != null && existing.first != pluginId) {
            throw IllegalArgumentException("OSC $number is already claimed by ${existing.first}")
        }
        oscClaims[number] = pluginId to interceptor
    }

    internal fun registerLifecycleListener(pluginId: String, listener: SessionLifecycleListener) {
        activeRegistration(pluginId)?.contributions?.lifecycleListeners?.add(listener)
    }

    internal fun registerTerminalAction(pluginId: String, action: PluginTerminalAction) {
        val registration = activeRegistration(pluginId) ?: return
        if (registration.contributions.actions.any { it.id == action.id }) {
            throw IllegalArgumentException("Duplicate terminal action id ${action.id}")
        }
        registration.contributions.actions.add(action)
        publishUiState()
    }

    internal fun registerSettingsSection(pluginId: String, section: PluginSettingsSection) {
        val registration = activeRegistration(pluginId) ?: return
        if (registration.contributions.settingsSections.any { it.id == section.id }) {
            throw IllegalArgumentException("Duplicate settings section id ${section.id}")
        }
        registration.contributions.settingsSections.add(section)
        publishUiState()
    }

    internal fun registerScreen(pluginId: String, screen: PluginScreen) {
        val registration = activeRegistration(pluginId) ?: return
        if (registration.contributions.screens.any { it.id == screen.id }) {
            throw IllegalArgumentException("Duplicate plugin screen id ${screen.id}")
        }
        registration.contributions.screens.add(screen)
        publishUiState()
    }

    internal fun requestScreen(pluginId: String, screenId: String) {
        val registration = activeRegistration(pluginId) ?: return
        if (registration.contributions.screens.none { it.id == screenId }) {
            throw IllegalArgumentException("Unknown screen $screenId for $pluginId")
        }
        _screenRequests.value = PluginScreenRequest(pluginId, screenId)
    }

    fun consumeScreenRequest() {
        _screenRequests.value = null
    }

    private fun activeRegistration(pluginId: String): Registration? =
        registrations[pluginId]?.takeIf { it.enabled }

    private fun sortedActiveRegistrations(): List<Registration> =
        registrations.values.filter { it.enabled }.sortedBy { it.manifest.id }

    fun dispatchTerminalInput(session: PluginSessionInfo, bytes: ByteArray) {
        val active = activeRegistrations
        if (active.isEmpty()) return
        for (registration in active) {
            val observers = registration.contributions.inputObservers
            if (observers.isEmpty()) continue
            val snapshot = bytes.copyOf()
            for (observer in observers.toList()) {
                runCatching { observer.onTerminalInput(session, snapshot) }
                    .onFailure { log("Plugin ${registration.plugin.id} failed in terminal input observer", it) }
            }
        }
    }

    fun dispatchTerminalOutput(session: PluginSessionInfo, bytes: ByteArray) {
        val active = activeRegistrations
        if (active.isEmpty()) return
        for (registration in active) {
            val observers = registration.contributions.outputObservers
            if (observers.isEmpty()) continue
            val snapshot = bytes.copyOf()
            for (observer in observers.toList()) {
                runCatching { observer.onTerminalOutput(session, snapshot) }
                    .onFailure { log("Plugin ${registration.plugin.id} failed in terminal output observer", it) }
            }
        }
    }

    fun interceptOsc(session: PluginSessionInfo, command: Int, payload: ByteArray): Boolean {
        val claim = oscClaims[command] ?: return false
        val (pluginId, interceptor) = claim
        val registration = activeRegistration(pluginId) ?: return false
        if (!OscPayloadPolicy.isValidPayload(payload)) {
            log("Rejected malformed or oversized OSC $command payload from plugin claim $pluginId", null)
            return true
        }
        val event = OscEvent(command, payload.copyOf())
        runCatching { interceptor.onOscEvent(session, event) }
            .onFailure { log("Plugin $pluginId failed in OSC interceptor", it) }
        return true
    }

    fun dispatchSessionAuthenticated(session: PluginSessionInfo) {
        dispatchLifecycle { it.onSessionAuthenticated(session) }
    }

    fun dispatchSessionConnected(session: PluginSessionInfo) {
        dispatchLifecycle { it.onSessionConnected(session) }
    }

    fun dispatchSessionDisconnected(session: PluginSessionInfo, reason: String?) {
        dispatchLifecycle { it.onSessionDisconnected(session, reason) }
    }

    private fun dispatchLifecycle(call: (SessionLifecycleListener) -> Unit) {
        for (registration in activeRegistrations) {
            for (listener in registration.contributions.lifecycleListeners.toList()) {
                runCatching { call(listener) }
                    .onFailure { log("Plugin ${registration.plugin.id} failed in lifecycle listener", it) }
            }
        }
    }

    fun invokeTerminalAction(pluginId: String, actionId: String) {
        val registration = activeRegistration(pluginId) ?: return
        val action = registration.contributions.actions.firstOrNull { it.id == actionId } ?: return
        runCatching { action.onInvoke() }
            .onFailure { log("Plugin $pluginId failed in terminal action $actionId", it) }
    }

    private fun publishUiState() {
        val active = sortedActiveRegistrations()
        activeRegistrations = active
        _uiState.value = PluginUiState(
            terminalActions = active.flatMap { registration ->
                registration.contributions.actions.map { RegisteredTerminalAction(registration.plugin.id, it) }
            },
            settingsSections = active.flatMap { registration ->
                registration.contributions.settingsSections.map {
                    RegisteredSettingsSection(registration.plugin.id, it)
                }
            },
            screens = active.flatMap { registration ->
                registration.contributions.screens.map {
                    RegisteredPluginScreen(registration.plugin.id, it)
                }
            },
            plugins = registrations.values.sortedBy { it.manifest.id }.map {
                PluginSummary(it.manifest, it.enabled)
            },
        )
    }

    companion object {
        private val REVERSE_DNS_ID = Regex("^[a-z][a-z0-9]*(\\.[a-z0-9][a-z0-9_-]*)+$")
    }
}
