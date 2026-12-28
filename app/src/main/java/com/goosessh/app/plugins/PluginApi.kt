package com.goosessh.app.plugins

import androidx.compose.runtime.Composable
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

enum class PluginCapability {
    TERMINAL_INPUT_OBSERVE,
    TERMINAL_OUTPUT_OBSERVE,
    TERMINAL_OSC,
    SESSION_LIFECYCLE,
    UI_TERMINAL_ACTION,
    UI_SETTINGS_SECTION,
    UI_SCREEN,
    PLUGIN_STORAGE,
}

data class PluginManifest(
    val id: String,
    val displayName: String,
    val version: String,
    val description: String,
    val capabilities: Set<PluginCapability>,
)

interface GoosePlugin {
    val id: String
    val manifest: PluginManifest

    fun onEnable(context: PluginContext)

    fun onDisable()
}

class PluginCapabilityException(message: String) : Exception(message)

class PluginValidationException(message: String) : IllegalArgumentException(message)

data class PluginSessionInfo(
    val sessionId: String,
    val hostConnectionId: String?,
    val hostNickname: String,
    val host: String,
    val port: Int,
)

data class PluginHostInfo(
    val connectionId: String,
    val displayName: String,
    val host: String,
)

interface PluginStorage {
    val directory: File
    fun file(name: String): File
    fun databaseFile(name: String): File
}

interface TerminalInputObserver {
    fun onTerminalInput(session: PluginSessionInfo, bytes: ByteArray)
}

interface TerminalOutputObserver {
    fun onTerminalOutput(session: PluginSessionInfo, bytes: ByteArray)
}

data class OscEvent(
    val command: Int,
    val payload: ByteArray,
)

interface OscEventInterceptor {
    fun onOscEvent(session: PluginSessionInfo, event: OscEvent)
}

interface SessionLifecycleListener {
    fun onSessionConnected(session: PluginSessionInfo) = Unit
    fun onSessionAuthenticated(session: PluginSessionInfo) = Unit
    fun onSessionDisconnected(session: PluginSessionInfo, reason: String?) = Unit
}

data class PluginTerminalAction(
    val id: String,
    val label: String,
    val onInvoke: () -> Unit,
)

data class PluginSettingsSection(
    val id: String,
    val title: String,
    val content: @Composable () -> Unit,
)

data class PluginScreen(
    val id: String,
    val title: String,
    val content: @Composable () -> Unit,
)

data class RegisteredTerminalAction(
    val pluginId: String,
    val action: PluginTerminalAction,
)

data class RegisteredSettingsSection(
    val pluginId: String,
    val section: PluginSettingsSection,
)

data class RegisteredPluginScreen(
    val pluginId: String,
    val screen: PluginScreen,
)

data class PluginSummary(
    val manifest: PluginManifest,
    val enabled: Boolean,
)

data class PluginUiState(
    val terminalActions: List<RegisteredTerminalAction> = emptyList(),
    val settingsSections: List<RegisteredSettingsSection> = emptyList(),
    val screens: List<RegisteredPluginScreen> = emptyList(),
    val plugins: List<PluginSummary> = emptyList(),
)

data class PluginScreenRequest(
    val pluginId: String,
    val screenId: String,
)

interface PluginStateStore {
    fun isEnabled(pluginId: String): Boolean?
    fun setEnabled(pluginId: String, enabled: Boolean)
}

interface PluginEnvironment {
    fun storageFor(pluginId: String): PluginStorage
    fun hostDirectory(): List<PluginHostInfo> = emptyList()
    fun sessionInfo(sessionId: String): PluginSessionInfo? = null
    fun sendTerminalInput(sessionId: String, bytes: ByteArray): Boolean = false
}

fun interface PluginLogger {
    fun log(message: String, throwable: Throwable?)
}

object OscPayloadPolicy {
    const val MAX_OSC_PAYLOAD_BYTES = 64 * 1024
    private val PRIVATE_RANGE = 1000..9999
    private val RESERVED = setOf(1337)

    fun isPrivateNumber(number: Int): Boolean = number in PRIVATE_RANGE && number !in RESERVED

    fun isValidPayload(payload: ByteArray): Boolean {
        if (payload.size > MAX_OSC_PAYLOAD_BYTES) return false
        if (payload.any { it == 0.toByte() }) return false
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(payload))
            true
        } catch (_: CharacterCodingException) {
            false
        }
    }
}

/**
 * Capability-checked, plugin-scoped view of the host. Every registration is owned
 * by [pluginId] and torn down when the plugin is disabled.
 */
class PluginContext internal constructor(
    val pluginId: String,
    val manifest: PluginManifest,
    private val host: PluginHost,
    private val environment: PluginEnvironment,
) {
    @Volatile
    private var active = true

    internal fun deactivate() {
        active = false
    }

    private fun ensureActiveAndCapability(capability: PluginCapability) {
        if (!active) throw PluginCapabilityException("Plugin $pluginId is disabled")
        if (capability !in manifest.capabilities) {
            throw PluginCapabilityException("Plugin $pluginId did not declare $capability")
        }
    }

    val storage: PluginStorage
        get() {
            ensureActiveAndCapability(PluginCapability.PLUGIN_STORAGE)
            return environment.storageFor(pluginId)
        }

    fun observeTerminalInput(observer: TerminalInputObserver) {
        ensureActiveAndCapability(PluginCapability.TERMINAL_INPUT_OBSERVE)
        host.registerInputObserver(pluginId, observer)
    }

    fun observeTerminalOutput(observer: TerminalOutputObserver) {
        ensureActiveAndCapability(PluginCapability.TERMINAL_OUTPUT_OBSERVE)
        host.registerOutputObserver(pluginId, observer)
    }

    fun claimOsc(number: Int, interceptor: OscEventInterceptor) {
        ensureActiveAndCapability(PluginCapability.TERMINAL_OSC)
        if (!OscPayloadPolicy.isPrivateNumber(number)) {
            throw IllegalArgumentException("OSC $number is not a claimable private OSC number")
        }
        host.registerOscClaim(pluginId, number, interceptor)
    }

    fun addSessionLifecycleListener(listener: SessionLifecycleListener) {
        ensureActiveAndCapability(PluginCapability.SESSION_LIFECYCLE)
        host.registerLifecycleListener(pluginId, listener)
    }

    fun addTerminalAction(action: PluginTerminalAction) {
        ensureActiveAndCapability(PluginCapability.UI_TERMINAL_ACTION)
        require(action.id.isNotBlank() && action.label.isNotBlank()) { "Terminal action needs id and label" }
        host.registerTerminalAction(pluginId, action)
    }

    fun addSettingsSection(section: PluginSettingsSection) {
        ensureActiveAndCapability(PluginCapability.UI_SETTINGS_SECTION)
        require(section.id.isNotBlank() && section.title.isNotBlank()) { "Settings section needs id and title" }
        host.registerSettingsSection(pluginId, section)
    }

    fun addScreen(screen: PluginScreen) {
        ensureActiveAndCapability(PluginCapability.UI_SCREEN)
        require(screen.id.isNotBlank() && screen.title.isNotBlank()) { "Plugin screen needs id and title" }
        host.registerScreen(pluginId, screen)
    }

    fun openScreen(screenId: String) {
        ensureActiveAndCapability(PluginCapability.UI_SCREEN)
        host.requestScreen(pluginId, screenId)
    }

    fun sessionInfo(sessionId: String): PluginSessionInfo? {
        ensureActiveAndCapability(PluginCapability.SESSION_LIFECYCLE)
        return environment.sessionInfo(sessionId)
    }

    fun knownHosts(): List<PluginHostInfo> {
        ensureActiveAndCapability(PluginCapability.SESSION_LIFECYCLE)
        return environment.hostDirectory()
    }

    fun sendTerminalInput(sessionId: String, bytes: ByteArray): Boolean {
        ensureActiveAndCapability(PluginCapability.TERMINAL_INPUT_OBSERVE)
        return environment.sendTerminalInput(sessionId, bytes)
    }
}
