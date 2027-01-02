package com.goosessh.app.ui

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.GooseApp
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.BiometricAuth
import com.goosessh.app.data.BiometricGatePolicy
import com.goosessh.app.data.BiometricPromptResult
import com.goosessh.app.data.BiometricUnlockDuration
import com.goosessh.app.data.ConnectionProfile
import com.goosessh.app.data.Secret
import com.goosessh.app.data.SessionSpec
import com.goosessh.app.shortcuts.LauncherShortcuts
import com.goosessh.app.ui.components.BiometricUnlockDialog
import com.goosessh.app.ui.screens.AddressBookScreen
import com.goosessh.app.ui.screens.ConnectionEditorDraft
import com.goosessh.app.ui.screens.ConnectionEditorScreen
import com.goosessh.app.ui.screens.HomeScreen
import com.goosessh.app.ui.screens.IdentityEditorScreen
import com.goosessh.app.ui.screens.KnownHostsScreen
import com.goosessh.app.ui.screens.PluginScreenRoute
import com.goosessh.app.ui.screens.PortForwardEditorScreen
import com.goosessh.app.ui.screens.SettingsScreen
import com.goosessh.app.ui.screens.SnippetEditorScreen
import com.goosessh.app.ui.screens.SnippetsScreen
import com.goosessh.app.ui.screens.TerminalScreen
import com.goosessh.app.ssh.SessionStatus
import kotlinx.coroutines.launch

private const val NEW_CONNECTION_DRAFT_KEY = "new-connection"

private sealed interface Screen {
    data object Home : Screen
    data class AddressBook(val initialTab: Int = 0) : Screen
    data class ConnectionEditor(val connectionId: String?) : Screen
    data class IdentityEditor(val identityId: String?) : Screen
    data object Snippets : Screen
    data class SnippetEditor(val snippetId: String?) : Screen
    data class PortForwardEditor(val portForwardId: String?) : Screen
    data object Settings : Screen
    data object KnownHosts : Screen
    data class Terminal(
        val spec: SessionSpec,
        val launchedFromShortcut: Boolean = false,
    ) : Screen
    data class PluginScreen(val pluginId: String, val screenId: String) : Screen
}

private fun Screen.toResumedScreen(): ResumedScreen? = when (this) {
    Screen.Home -> ResumedScreen.Home
    is Screen.AddressBook -> ResumedScreen.AddressBook(initialTab)
    is Screen.ConnectionEditor -> ResumedScreen.ConnectionEditor(connectionId)
    is Screen.IdentityEditor -> ResumedScreen.IdentityEditor(identityId)
    Screen.Snippets -> ResumedScreen.Snippets
    is Screen.SnippetEditor -> ResumedScreen.SnippetEditor(snippetId)
    is Screen.PortForwardEditor -> ResumedScreen.PortForwardEditor(portForwardId)
    Screen.Settings -> ResumedScreen.Settings
    Screen.KnownHosts -> ResumedScreen.KnownHosts
    is Screen.PluginScreen -> ResumedScreen.PluginScreen(pluginId, screenId)
    is Screen.Terminal -> null
}

private fun restoreBackStack(store: NavigationResumeStore, repository: AppRepository): List<Screen> {
    val state = repository.state.value
    val restored = mutableListOf<Screen>()
    for (resumed in store.load()) {
        val screen: Screen? = when (resumed) {
            ResumedScreen.Home -> Screen.Home
            is ResumedScreen.AddressBook -> Screen.AddressBook(resumed.initialTab)
            is ResumedScreen.ConnectionEditor -> {
                if (resumed.connectionId == null || state.connections.any { it.id == resumed.connectionId }) {
                    Screen.ConnectionEditor(resumed.connectionId)
                } else {
                    null
                }
            }
            is ResumedScreen.IdentityEditor -> {
                if (resumed.identityId == null || state.identities.any { it.id == resumed.identityId }) {
                    Screen.IdentityEditor(resumed.identityId)
                } else {
                    null
                }
            }
            ResumedScreen.Snippets -> Screen.Snippets
            is ResumedScreen.SnippetEditor -> {
                if (resumed.snippetId == null || state.snippets.any { it.id == resumed.snippetId }) {
                    Screen.SnippetEditor(resumed.snippetId)
                } else {
                    null
                }
            }
            is ResumedScreen.PortForwardEditor -> {
                if (resumed.portForwardId == null || state.portForwards.any { it.id == resumed.portForwardId }) {
                    Screen.PortForwardEditor(resumed.portForwardId)
                } else {
                    null
                }
            }
            ResumedScreen.Settings -> Screen.Settings
            ResumedScreen.KnownHosts -> Screen.KnownHosts
            is ResumedScreen.PluginScreen -> Screen.PluginScreen(resumed.pluginId, resumed.screenId)
        }
        if (screen != null) restored += screen
    }
    if (restored.firstOrNull() !is Screen.Home) {
        restored.add(0, Screen.Home)
    }
    return restored
}

@Composable
fun AppRoot(
    repository: AppRepository,
    pendingSessionKey: String? = null,
    pendingShortcut: LauncherShortcuts.Target? = null,
    onPendingSessionHandled: () -> Unit = {},
    onPendingShortcutHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val fragmentActivity = context as? FragmentActivity
    val app = context.applicationContext as GooseApp
    val resumeStore = remember(context) { NavigationResumeStore(context) }
    val backStack = remember {
        mutableStateListOf<Screen>().apply {
            addAll(restoreBackStack(resumeStore, repository))
        }
    }
    val connectionDrafts = remember { mutableMapOf<String, ConnectionEditorDraft>() }
    val pluginUi by app.plugins.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var pendingUnlockConnectionId by remember { mutableStateOf<String?>(null) }
    var pendingUnlockFromShortcut by remember { mutableStateOf(false) }
    var pendingUnlockBusy by remember { mutableStateOf(false) }
    var pendingUnlockError by remember { mutableStateOf<String?>(null) }
    var biometricGateBusy by remember { mutableStateOf(false) }
    var biometricUnavailableConnection by remember { mutableStateOf<ConnectionProfile?>(null) }

    LaunchedEffect(resumeStore) {
        snapshotFlow { backStack.toList() }.collect { stack ->
            resumeStore.save(stack.mapNotNull { it.toResumedScreen() })
        }
    }

    fun push(screen: Screen) {
        backStack.add(screen)
    }

    fun pop() {
        val top = backStack.lastOrNull()
        if (top is Screen.ConnectionEditor) {
            connectionDrafts.remove(top.connectionId ?: NEW_CONNECTION_DRAFT_KEY)
        }
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    fun launchTerminal(connectionId: String, launchedFromShortcut: Boolean, unlockedPrivateKey: String?) {
        val spec = repository.sessionSpecFor(connectionId, unlockedPrivateKey) ?: run {
            Toast.makeText(context, "Connection not found", Toast.LENGTH_SHORT).show()
            return
        }
        if (launchedFromShortcut) {
            while (backStack.lastOrNull() is Screen.Terminal) {
                backStack.removeAt(backStack.lastIndex)
            }
            push(Screen.Terminal(spec, launchedFromShortcut = true))
        } else {
            push(Screen.Terminal(spec))
        }
    }

    fun authenticateConnectionGate(connection: ConnectionProfile, onSuccess: () -> Unit) {
        if (biometricGateBusy) return
        val hostActivity = fragmentActivity
        if (hostActivity == null || !BiometricAuth.isAvailable(hostActivity)) {
            biometricUnavailableConnection = connection
            return
        }
        biometricGateBusy = true
        scope.launch {
            val result = BiometricAuth.authenticate(
                activity = hostActivity,
                title = "Unlock ${connection.displayName()}",
                subtitle = "Confirm biometrics to connect to ${connection.host}",
            )
            biometricGateBusy = false
            when (result) {
                BiometricPromptResult.Success -> onSuccess()
                BiometricPromptResult.Cancelled -> Unit
                is BiometricPromptResult.Failed ->
                    Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun proceedToOpenConnection(connectionId: String, launchedFromShortcut: Boolean) {
        val state = repository.state.value
        val connection = state.connections.firstOrNull { it.id == connectionId } ?: run {
            Toast.makeText(context, "Connection not found", Toast.LENGTH_SHORT).show()
            return
        }
        if (connection.host.isBlank()) {
            if (!launchedFromShortcut) push(Screen.ConnectionEditor(connection.id))
            return
        }
        val identity = state.identities.firstOrNull { it.id == connection.identityId }
        val lockedKey = identity?.privateKey as? Secret.BiometricLocked
        if (identity != null && lockedKey != null) {
            val cached = app.biometricUnlockCache.get(identity.id)
            if (cached == null) {
                pendingUnlockConnectionId = connectionId
                pendingUnlockFromShortcut = launchedFromShortcut
                pendingUnlockError = null
                return
            }
            launchTerminal(connectionId, launchedFromShortcut, cached)
        } else {
            launchTerminal(connectionId, launchedFromShortcut, null)
        }
    }

    fun requestOpenConnection(connectionId: String, launchedFromShortcut: Boolean = false) {
        val connection = repository.state.value.connections.firstOrNull { it.id == connectionId } ?: run {
            Toast.makeText(context, "Connection not found", Toast.LENGTH_SHORT).show()
            return
        }
        if (connection.host.isBlank()) {
            if (!launchedFromShortcut) push(Screen.ConnectionEditor(connection.id))
            return
        }
        val identity = repository.state.value.identities.firstOrNull { it.id == connection.identityId }
        val keyCached = identity != null && app.biometricUnlockCache.get(identity.id) != null
        val biometricsAvailable = fragmentActivity?.let { BiometricAuth.isAvailable(it) } == true
        val needsHostGate = BiometricGatePolicy.needsSeparateHostGate(
            connectionRequiresBiometric = connection.requireBiometricUnlock,
            identityPrivateKey = identity?.privateKey,
            keyAlreadyCached = keyCached,
        ) || (connection.requireBiometricUnlock && !biometricsAvailable)
        if (needsHostGate) {
            authenticateConnectionGate(connection) {
                proceedToOpenConnection(connectionId, launchedFromShortcut)
            }
        } else {
            proceedToOpenConnection(connectionId, launchedFromShortcut)
        }
    }

    fun openActiveSession(spec: SessionSpec) {
        val connection = spec.connectionId?.let { id ->
            repository.state.value.connections.firstOrNull { it.id == id }
        }
        if (connection?.requireBiometricUnlock == true) {
            authenticateConnectionGate(connection) { push(Screen.Terminal(spec)) }
        } else {
            push(Screen.Terminal(spec))
        }
    }

    LaunchedEffect(app.plugins) {
        app.plugins.screenRequests.collect { request ->
            if (request != null) {
                push(Screen.PluginScreen(request.pluginId, request.screenId))
                app.plugins.consumeScreenRequest()
            }
        }
    }

    LaunchedEffect(pluginUi.screens) {
        val valid = pluginUi.screens.map { it.pluginId to it.screen.id }.toSet()
        val stale = backStack.filterIsInstance<Screen.PluginScreen>()
            .filter { (it.pluginId to it.screenId) !in valid }
        stale.forEach { backStack.remove(it) }
    }

    LaunchedEffect(pendingSessionKey) {
        val key = pendingSessionKey ?: return@LaunchedEffect
        val session = app.sessions.getActive(key)
        if (session != null) {
            val spec = session.spec
            val openSession = {
                while (backStack.lastOrNull() is Screen.Terminal) {
                    backStack.removeAt(backStack.lastIndex)
                }
                push(Screen.Terminal(spec))
            }
            val connection = spec.connectionId?.let { id ->
                repository.state.value.connections.firstOrNull { it.id == id }
            }
            if (connection?.requireBiometricUnlock == true) {
                authenticateConnectionGate(connection) { openSession() }
            } else {
                openSession()
            }
        }
        onPendingSessionHandled()
    }

    LaunchedEffect(pendingShortcut) {
        val target = pendingShortcut ?: return@LaunchedEffect
        when (target) {
            is LauncherShortcuts.Target.Connection -> {
                val connection = repository.state.value.connections.firstOrNull { it.id == target.id }
                when {
                    connection == null -> {
                        Toast.makeText(context, "Connection not found", Toast.LENGTH_SHORT).show()
                        push(Screen.AddressBook(initialTab = 0))
                    }
                    connection.host.isBlank() -> push(Screen.ConnectionEditor(connection.id))
                    else -> requestOpenConnection(connection.id, launchedFromShortcut = true)
                }
            }

            is LauncherShortcuts.Target.PortForward -> {
                val forward = repository.state.value.portForwards.firstOrNull { it.id == target.id }
                if (forward == null) {
                    Toast.makeText(context, "Port forward not found", Toast.LENGTH_SHORT).show()
                    push(Screen.AddressBook(initialTab = 2))
                } else {
                    repository.setPortForwardEnabled(forward.id, true)
                    val connection = repository.state.value.connections
                        .firstOrNull { it.id == forward.connectionId }
                    when {
                        connection == null -> {
                            Toast.makeText(
                                context,
                                "Connection for this port forward no longer exists",
                                Toast.LENGTH_SHORT,
                            ).show()
                            push(Screen.AddressBook(initialTab = 2))
                        }
                        connection.host.isBlank() -> {
                            Toast.makeText(
                                context,
                                "Set a host for ${connection.displayName()} before starting this port forward",
                                Toast.LENGTH_LONG,
                            ).show()
                            push(Screen.ConnectionEditor(connection.id))
                        }
                        else -> {
                            val active = app.sessions.getActive(connection.id)
                            if (active != null && active.status.value is SessionStatus.Connected) {
                                active.startPortForwardNow(forward)
                            }
                            requestOpenConnection(connection.id, launchedFromShortcut = true)
                        }
                    }
                }
            }
        }
        onPendingShortcutHandled()
    }

    BackHandler(enabled = backStack.size > 1) { pop() }

    when (val screen = backStack.last()) {
        Screen.Home -> HomeScreen(
            repository = repository,
            onOpenConnections = { push(Screen.AddressBook(initialTab = 0)) },
            onOpenTerminal = { spec -> push(Screen.Terminal(spec)) },
            onOpenActiveSession = { spec -> openActiveSession(spec) },
            onOpenConnection = { id -> requestOpenConnection(id) },
            onOpenSnippets = { push(Screen.Snippets) },
            onOpenPortForwards = { push(Screen.AddressBook(initialTab = 2)) },
            onOpenSettings = { push(Screen.Settings) },
            onEditConnection = { id -> push(Screen.ConnectionEditor(id)) },
        )

        is Screen.AddressBook -> AddressBookScreen(
            repository = repository,
            initialTab = screen.initialTab,
            onTabChanged = { page ->
                val topIndex = backStack.lastIndex
                val top = backStack.getOrNull(topIndex)
                if (top is Screen.AddressBook && top.initialTab != page) {
                    backStack[topIndex] = top.copy(initialTab = page)
                }
            },
            onBack = { pop() },
            onOpenTerminal = { connectionId -> requestOpenConnection(connectionId) },
            onEditConnection = { id ->
                val topIndex = backStack.lastIndex
                val top = backStack[topIndex]
                if (top is Screen.AddressBook) {
                    backStack[topIndex] = top.copy(initialTab = 0)
                }
                push(Screen.ConnectionEditor(id))
            },
            onEditIdentity = { id ->
                val topIndex = backStack.lastIndex
                val top = backStack[topIndex]
                if (top is Screen.AddressBook) {
                    backStack[topIndex] = top.copy(initialTab = 1)
                }
                push(Screen.IdentityEditor(id))
            },
            onEditPortForward = { id ->
                val topIndex = backStack.lastIndex
                val top = backStack[topIndex]
                if (top is Screen.AddressBook) {
                    backStack[topIndex] = top.copy(initialTab = 2)
                }
                push(Screen.PortForwardEditor(id))
            },
        )

        is Screen.ConnectionEditor -> {
            val draftKey = screen.connectionId ?: NEW_CONNECTION_DRAFT_KEY
            val draft = connectionDrafts.getOrPut(draftKey) {
                ConnectionEditorDraft(
                    repository.state.value.connections.firstOrNull { it.id == screen.connectionId },
                )
            }
            ConnectionEditorScreen(
                repository = repository,
                connectionId = screen.connectionId,
                draft = draft,
                onBack = {
                    connectionDrafts.remove(draftKey)
                    pop()
                },
                onNewIdentity = { push(Screen.IdentityEditor(null)) },
            )
        }

        is Screen.IdentityEditor -> IdentityEditorScreen(
            repository = repository,
            identityId = screen.identityId,
            onBack = { pop() },
        )

        Screen.Snippets -> SnippetsScreen(
            repository = repository,
            onBack = { pop() },
            onEditSnippet = { id -> push(Screen.SnippetEditor(id)) },
        )

        is Screen.SnippetEditor -> SnippetEditorScreen(
            repository = repository,
            snippetId = screen.snippetId,
            onBack = { pop() },
        )

        is Screen.PortForwardEditor -> PortForwardEditorScreen(
            repository = repository,
            portForwardId = screen.portForwardId,
            onBack = { pop() },
        )

        Screen.Settings -> SettingsScreen(
            repository = repository,
            onBack = { pop() },
            onManageKnownHosts = { push(Screen.KnownHosts) },
        )

        Screen.KnownHosts -> KnownHostsScreen(
            repository = repository,
            onBack = { pop() },
        )

        is Screen.PluginScreen -> {
            val registered = pluginUi.screens.firstOrNull {
                it.pluginId == screen.pluginId && it.screen.id == screen.screenId
            }
            if (registered != null) {
                PluginScreenRoute(registered = registered, onBack = { pop() })
            } else {
                LaunchedEffect(screen.pluginId, screen.screenId) { pop() }
            }
        }

        is Screen.Terminal -> TerminalScreen(
            repository = repository,
            spec = screen.spec,
            onBack = {
                if (screen.launchedFromShortcut) {
                    activity?.finish()
                } else {
                    pop()
                }
            },
            onSessionExited = {
                if (screen.launchedFromShortcut) {
                    activity?.finish()
                } else {
                    while (backStack.lastOrNull() is Screen.Terminal) {
                        backStack.removeAt(backStack.lastIndex)
                    }
                    if (backStack.lastOrNull() !is Screen.AddressBook) {
                        backStack.add(Screen.AddressBook(initialTab = 0))
                    }
                }
            },
        )
    }

    val unavailableConnection = biometricUnavailableConnection
    if (unavailableConnection != null) {
        AlertDialog(
            onDismissRequest = { biometricUnavailableConnection = null },
            title = { Text("Biometric unlock unavailable") },
            text = {
                Text(
                    "${unavailableConnection.displayName()} is set to require biometric unlock. " +
                        "Set up a fingerprint or face unlock in Android settings first.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        biometricUnavailableConnection = null
                        runCatching { context.startActivity(BiometricAuth.enrollmentIntent()) }
                    },
                ) { Text("Open settings") }
            },
            dismissButton = {
                TextButton(onClick = { biometricUnavailableConnection = null }) { Text("Cancel") }
            },
        )
    }

    val unlockConnectionId = pendingUnlockConnectionId
    if (unlockConnectionId != null) {
        val state = repository.state.value
        val identityId = state.connections.firstOrNull { it.id == unlockConnectionId }?.identityId
        val identity = state.identities.firstOrNull { it.id == identityId }
        if (identity != null) {
            BiometricUnlockDialog(
                identityName = identity.displayName(),
                busy = pendingUnlockBusy,
                error = pendingUnlockError,
                onDismiss = {
                    if (!pendingUnlockBusy) {
                        pendingUnlockConnectionId = null
                        pendingUnlockError = null
                    }
                },
                onUnlock = { duration ->
                    val locked = identity.privateKey as? Secret.BiometricLocked
                    val hostActivity = fragmentActivity
                    if (locked == null || hostActivity == null) {
                        pendingUnlockError = "Biometric unlock is unavailable in this context"
                    } else {
                        pendingUnlockBusy = true
                        pendingUnlockError = null
                        scope.launch {
                            val result = app.biometricCipher.decrypt(hostActivity, locked.ciphertext)
                            result.onSuccess { plaintext ->
                                app.biometricUnlockCache.put(identity.id, plaintext, duration)
                                val connectionId = pendingUnlockConnectionId
                                val fromShortcut = pendingUnlockFromShortcut
                                pendingUnlockBusy = false
                                pendingUnlockConnectionId = null
                                pendingUnlockError = null
                                if (connectionId != null) {
                                    launchTerminal(connectionId, fromShortcut, plaintext)
                                }
                            }.onFailure { failure ->
                                pendingUnlockBusy = false
                                pendingUnlockError = failure.message ?: "Biometric unlock failed"
                            }
                        }
                    }
                },
            )
        }
    }

}
