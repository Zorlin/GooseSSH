package com.goosessh.app.ui

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.goosessh.app.GooseApp
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.SessionSpec
import com.goosessh.app.shortcuts.LauncherShortcuts
import com.goosessh.app.ui.screens.AddressBookScreen
import com.goosessh.app.ui.screens.ConnectionEditorScreen
import com.goosessh.app.ui.screens.HomeScreen
import com.goosessh.app.ui.screens.IdentityEditorScreen
import com.goosessh.app.ui.screens.KnownHostsScreen
import com.goosessh.app.ui.screens.PortForwardEditorScreen
import com.goosessh.app.ui.screens.SettingsScreen
import com.goosessh.app.ui.screens.SnippetEditorScreen
import com.goosessh.app.ui.screens.SnippetsScreen
import com.goosessh.app.ui.screens.TerminalScreen
import com.goosessh.app.ssh.SessionStatus

private sealed interface Screen {
    data object Home : Screen
    data class AddressBook(val initialTab: Int = 1) : Screen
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
    val app = context.applicationContext as GooseApp
    val backStack = remember { mutableStateListOf<Screen>(Screen.Home) }

    fun push(screen: Screen) {
        backStack.add(screen)
    }

    fun pop() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    LaunchedEffect(pendingSessionKey) {
        val key = pendingSessionKey ?: return@LaunchedEffect
        val session = app.sessions.getActive(key)
        if (session != null) {
            while (backStack.lastOrNull() is Screen.Terminal) {
                backStack.removeAt(backStack.lastIndex)
            }
            push(Screen.Terminal(session.spec))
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
                        push(Screen.AddressBook(initialTab = 1))
                    }
                    connection.host.isBlank() -> push(Screen.ConnectionEditor(connection.id))
                    else -> {
                        val spec = repository.sessionSpecFor(connection.id)
                        if (spec == null) {
                            Toast.makeText(context, "Connection not found", Toast.LENGTH_SHORT).show()
                            push(Screen.AddressBook(initialTab = 1))
                        } else {
                            while (backStack.lastOrNull() is Screen.Terminal) {
                                backStack.removeAt(backStack.lastIndex)
                            }
                            push(Screen.Terminal(spec, launchedFromShortcut = true))
                        }
                    }
                }
            }

            is LauncherShortcuts.Target.PortForward -> {
                val forward = repository.state.value.portForwards.firstOrNull { it.id == target.id }
                if (forward == null) {
                    Toast.makeText(context, "Port forward not found", Toast.LENGTH_SHORT).show()
                    push(Screen.AddressBook(initialTab = 0))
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
                            push(Screen.AddressBook(initialTab = 0))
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
                            val spec = repository.sessionSpecFor(connection.id)
                            if (spec == null) {
                                Toast.makeText(context, "Connection not found", Toast.LENGTH_SHORT).show()
                                push(Screen.AddressBook(initialTab = 0))
                            } else {
                                val active = app.sessions.getActive(connection.id)
                                if (active != null && active.status.value is SessionStatus.Connected) {
                                    active.startPortForwardNow(forward)
                                }
                                while (backStack.lastOrNull() is Screen.Terminal) {
                                    backStack.removeAt(backStack.lastIndex)
                                }
                                push(Screen.Terminal(spec, launchedFromShortcut = true))
                            }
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
            onOpenConnections = { push(Screen.AddressBook(initialTab = 1)) },
            onOpenTerminal = { spec -> push(Screen.Terminal(spec)) },
            onOpenSnippets = { push(Screen.Snippets) },
            onOpenPortForwards = { push(Screen.AddressBook(initialTab = 0)) },
            onOpenSettings = { push(Screen.Settings) },
            onEditConnection = { id -> push(Screen.ConnectionEditor(id)) },
        )

        is Screen.AddressBook -> AddressBookScreen(
            repository = repository,
            initialTab = screen.initialTab,
            onBack = { pop() },
            onOpenTerminal = { connectionId ->
                repository.sessionSpecFor(connectionId)?.let { spec ->
                    push(Screen.Terminal(spec))
                }
            },
            onEditConnection = { id -> push(Screen.ConnectionEditor(id)) },
            onEditIdentity = { id -> push(Screen.IdentityEditor(id)) },
            onEditPortForward = { id -> push(Screen.PortForwardEditor(id)) },
        )

        is Screen.ConnectionEditor -> ConnectionEditorScreen(
            repository = repository,
            connectionId = screen.connectionId,
            onBack = { pop() },
            onNewIdentity = { push(Screen.IdentityEditor(null)) },
        )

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
                        backStack.add(Screen.AddressBook(initialTab = 1))
                    }
                }
            },
        )
    }
}
