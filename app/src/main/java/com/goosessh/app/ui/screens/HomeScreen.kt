package com.goosessh.app.ui.screens

import com.goosessh.app.ui.components.AppOutlinedTextField

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.GooseApp
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.AppState
import com.goosessh.app.data.SessionSpec
import com.goosessh.app.shortcuts.LauncherShortcuts
import com.goosessh.app.ssh.SessionStatus
import com.goosessh.app.ssh.TerminalSession
import com.goosessh.app.ui.components.ConnectionCard
import com.goosessh.app.ui.components.ConfirmDialog
import com.goosessh.app.ui.components.InfoRow
import com.goosessh.app.ui.components.GooseTopBar
import com.goosessh.app.ui.components.SecretTextField
import com.goosessh.app.ui.components.SectionTitle

@Composable
fun HomeScreen(
    repository: AppRepository,
    onOpenConnections: () -> Unit,
    onOpenTerminal: (SessionSpec) -> Unit,
    onOpenActiveSession: (SessionSpec) -> Unit,
    onOpenConnection: (String) -> Unit,
    onOpenSnippets: () -> Unit,
    onOpenPortForwards: () -> Unit,
    onOpenSettings: () -> Unit,
    onEditConnection: (String?) -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val sessionManager = remember(context) {
        (context.applicationContext as GooseApp).sessions
    }
    val activeSessions by sessionManager.sessions.collectAsStateWithLifecycle()
    val backgroundedKeys by sessionManager.backgrounded.collectAsStateWithLifecycle()
    var showQuickConnect by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    val frequent = remember(state.connections) {
        state.connections
            .filter { it.connectionCount > 0 || it.lastConnectedAt > 0 }
            .sortedByDescending { it.lastConnectedAt }
            .take(5)
    }
    val identityNames = remember(state.identities) {
        state.identities.associate { it.id to it.displayName() }
    }
    val groupNames = remember(state.groups) {
        state.groups.associate { it.id to it.name }
    }

    Scaffold(
        topBar = {
            GooseTopBar(
                title = "GooseSSH",
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    onClick = { showQuickConnect = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                modifier = Modifier.size(36.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Quick Connect",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Connect to a new host",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                            )
                        }
                    }
                }
            }

            if (activeSessions.isNotEmpty()) {
                item { SectionTitle("Active sessions") }
                items(activeSessions.entries.toList(), key = { "session_${it.key}" }) { (key, session) ->
                    ActiveSessionCard(
                        session = session,
                        isBackground = key in backgroundedKeys,
                        onOpen = { onOpenActiveSession(session.spec) },
                        onClose = { sessionManager.close(key) },
                    )
                }
            }

            if (frequent.isNotEmpty()) {
                item { SectionTitle("Frequently used") }
                items(frequent, key = { "frequent_${it.id}" }) { connection ->
                    ConnectionCard(
                        connection = connection,
                        identityLabel = connection.identityId?.let { identityNames[it] },
                        groupLabels = connection.groupIds.mapNotNull { groupNames[it] },
                        onClick = { onOpenConnection(connection.id) },
                        onEdit = { onEditConnection(connection.id) },
                        onDuplicate = { repository.duplicateConnection(connection) },
                        onShortcut = {
                            if (!LauncherShortcuts.pinConnection(context, connection)) {
                                Toast.makeText(
                                    context,
                                    "This launcher does not support home screen shortcuts",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        onDelete = { pendingDelete = connection.id },
                    )
                }
            }

            item {
                SectionTitle("Library")
                Spacer(Modifier.height(2.dp))
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        InfoRow(
                            icon = Icons.Default.Dns,
                            title = "Hosts",
                            subtitle = buildString {
                                append("${state.connections.size} saved")
                                if (state.identities.isNotEmpty()) {
                                    append("  ·  ${state.identities.size} identities")
                                }
                            },
                            trailing = { Text("Open", color = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenConnections),
                        )
                        InfoRow(
                            icon = Icons.Default.Code,
                            title = "Snippets",
                            subtitle = "${state.snippets.size} saved commands",
                            trailing = { Text("Open", color = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenSnippets),
                        )
                        InfoRow(
                            icon = Icons.Default.Lan,
                            title = "Port forwards",
                            subtitle = "${state.portForwards.size} configured",
                            trailing = { Text("Open", color = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenPortForwards),
                        )
                        InfoRow(
                            icon = Icons.Default.Settings,
                            title = "Settings",
                            subtitle = "Appearance, terminal and security",
                            trailing = { Text("Open", color = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenSettings),
                        )
                    }
                }
            }

            if (state.connections.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("Welcome to GooseSSH", fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Use Quick Connect for a one-off session, or save identities and connections for one-tap access later.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { onEditConnection(null) }) {
                                Text("Create your first connection")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQuickConnect) {
        QuickConnectDialog(
            repository = repository,
            state = state,
            onDismiss = { showQuickConnect = false },
            onConnect = { spec ->
                showQuickConnect = false
                onOpenTerminal(spec)
            },
        )
    }

    val deleteId = pendingDelete
    if (deleteId != null) {
        val connection = state.connections.firstOrNull { it.id == deleteId }
        ConfirmDialog(
            title = "Delete connection?",
            message = "Delete ${connection?.displayName() ?: "this connection"}? This cannot be undone.",
            onConfirm = { repository.deleteConnection(deleteId) },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun ActiveSessionCard(
    session: TerminalSession,
    isBackground: Boolean,
    onOpen: () -> Unit,
    onClose: () -> Unit,
) {
    val status by session.status.collectAsStateWithLifecycle()
    val subtitle = when (val current = status) {
        SessionStatus.Connecting -> "Connecting…"
        SessionStatus.Authenticating -> "Authenticating…"
        is SessionStatus.Connected -> buildString {
            if (isBackground) append("Running in background · ")
            append("Connected to ${current.host}:${current.port}")
        }
        is SessionStatus.Exited -> "Session ended"
        is SessionStatus.Disconnected -> current.reason?.let { "Disconnected · $it" } ?: "Disconnected"
        is SessionStatus.Failed -> "Connection failed"
    }
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Terminal,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(26.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = session.spec.displayName(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close session")
            }
        }
    }
}

@Composable
private fun QuickConnectDialog(
    repository: AppRepository,
    state: AppState,
    onDismiss: () -> Unit,
    onConnect: (SessionSpec) -> Unit,
) {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("22") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var save by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick Connect") },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AppOutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Host (or user@host)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                AppOutlinedTextField(
                    value = port,
                    onValueChange = { input -> port = input.filter { it.isDigit() }.take(5) },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                AppOutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                SecretTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Password (optional)",
                    supportingText = if (state.identities.isEmpty()) null else "Leave blank to be prompted on connect",
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = save, onCheckedChange = { save = it })
                    Text("Save this connection", modifier = Modifier.weight(1f))
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    var cleanHost = host.trim()
                    var cleanUser = username.trim()
                    if (cleanUser.isEmpty() && cleanHost.contains('@')) {
                        val parts = cleanHost.split('@', limit = 2)
                        cleanUser = parts[0]
                        cleanHost = parts[1]
                    }
                    val parsedPort = port.trim().toIntOrNull()
                    when {
                        cleanHost.isBlank() -> error = "Host is required"
                        cleanUser.isBlank() -> error = "Username is required"
                        parsedPort == null || parsedPort !in 1..65535 ->
                            error = "Port must be between 1 and 65535"
                        else -> {
                            val spec = if (save) {
                                repository.saveQuickConnection(cleanHost, parsedPort, cleanUser, password)
                            } else {
                                repository.quickSessionSpec(cleanHost, parsedPort, cleanUser, password)
                            }
                            onConnect(spec)
                        }
                    }
                },
            ) { Text("Connect") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
