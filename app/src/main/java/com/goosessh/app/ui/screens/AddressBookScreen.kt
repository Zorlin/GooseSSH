package com.goosessh.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.ConnectionProfile
import com.goosessh.app.data.Identity
import com.goosessh.app.data.PortForward
import com.goosessh.app.shortcuts.LauncherShortcuts
import com.goosessh.app.ui.components.ConfirmDialog
import com.goosessh.app.ui.components.ConnectionCard
import com.goosessh.app.ui.components.EmptyState
import com.goosessh.app.ui.components.IdentityCard
import com.goosessh.app.ui.components.GooseTopBar
import com.goosessh.app.ui.components.PortForwardCard

@Composable
fun AddressBookScreen(
    repository: AppRepository,
    initialTab: Int = 0, // 0 = Connections, 1 = Identities, 2 = Port forwards
    onTabChanged: (Int) -> Unit = {},
    onBack: () -> Unit,
    onOpenTerminal: (String) -> Unit,
    onEditConnection: (String?) -> Unit,
    onEditIdentity: (String?) -> Unit,
    onEditPortForward: (String?) -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pinConnectionShortcut: (ConnectionProfile) -> Unit = { connection ->
        if (!LauncherShortcuts.pinConnection(context, connection)) {
            Toast.makeText(
                context,
                "This launcher does not support home screen shortcuts",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val pinPortForwardShortcut: (PortForward) -> Unit = { forward ->
        if (!LauncherShortcuts.pinPortForward(context, forward)) {
            Toast.makeText(
                context,
                "This launcher does not support home screen shortcuts",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val pagerState = rememberPagerState(
        initialPage = initialTab.coerceIn(0, 2),
        pageCount = { 3 },
    )
    val scope = rememberCoroutineScope()
    val tab = pagerState.currentPage
    LaunchedEffect(tab) { onTabChanged(tab) }
    var selectedGroupId by rememberSaveable { mutableStateOf<String?>(null) }

    var deleteConnectionId by remember { mutableStateOf<String?>(null) }
    var deleteIdentityId by remember { mutableStateOf<String?>(null) }
    var deletePortForwardId by remember { mutableStateOf<String?>(null) }

    val identityLabels = remember(state.identities) {
        state.identities.associate { it.id to it.displayName() }
    }
    val groupLabels = remember(state.groups) {
        state.groups.associate { it.id to it.name }
    }
    val connectionLabels = remember(state.connections) {
        state.connections.associate { it.id to it.displayName() }
    }
    val visibleConnections: List<ConnectionProfile> = remember(state.connections, selectedGroupId) {
        state.connections
            .filter { selectedGroupId == null || it.groupIds.contains(selectedGroupId) }
            .sortedWith(compareByDescending<ConnectionProfile> { it.lastConnectedAt }.thenBy { it.displayName().lowercase() })
    }

    Scaffold(
        topBar = {
            GooseTopBar(title = "Hosts", onBack = onBack)
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    when (tab) {
                        0 -> onEditConnection(null)
                        1 -> onEditIdentity(null)
                        else -> onEditPortForward(null)
                    }
                },
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            TabRow(selectedTabIndex = tab) {
                Tab(
                    selected = tab == 0,
                    onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                    text = { Text("Connections") },
                )
                Tab(
                    selected = tab == 1,
                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                    text = { Text("Identities") },
                )
                Tab(
                    selected = tab == 2,
                    onClick = { scope.launch { pagerState.animateScrollToPage(2) } },
                    text = { Text("Port forwards") },
                )
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { page ->
                when (page) {
                    0 -> ConnectionsTab(
                        connections = visibleConnections,
                        allEmpty = state.connections.isEmpty(),
                        groups = state.groups,
                        selectedGroupId = selectedGroupId,
                        onSelectGroup = { selectedGroupId = it },
                        identityLabels = identityLabels,
                        groupLabels = groupLabels,
                        onClickConnect = { connection ->
                            if (connection.host.isBlank()) {
                                onEditConnection(connection.id)
                            } else {
                                onOpenTerminal(connection.id)
                            }
                        },
                        onEdit = { onEditConnection(it.id) },
                        onDuplicate = { repository.duplicateConnection(it) },
                        onShortcut = pinConnectionShortcut,
                        onDelete = { deleteConnectionId = it.id },
                        onAdd = { onEditConnection(null) },
                    )

                    1 -> IdentityTab(
                        identities = state.identities,
                        onEdit = { onEditIdentity(it.id) },
                        onDelete = { deleteIdentityId = it.id },
                        onAdd = { onEditIdentity(null) },
                    )

                    else -> PortForwardsTab(
                        forwards = state.portForwards,
                        connectionLabels = connectionLabels,
                        onEdit = { onEditPortForward(it.id) },
                        onShortcut = pinPortForwardShortcut,
                        onDelete = { deletePortForwardId = it.id },
                        onToggle = { forward, enabled -> repository.setPortForwardEnabled(forward.id, enabled) },
                        onAdd = { onEditPortForward(null) },
                    )
                }
            }
        }
    }

    val delConnection = deleteConnectionId
    if (delConnection != null) {
        val connection = state.connections.firstOrNull { it.id == delConnection }
        ConfirmDialog(
            title = "Delete connection?",
            message = "Delete ${connection?.displayName() ?: "this connection"}?",
            onConfirm = { repository.deleteConnection(delConnection) },
            onDismiss = { deleteConnectionId = null },
        )
    }

    val delIdentity = deleteIdentityId
    if (delIdentity != null) {
        val identity = state.identities.firstOrNull { it.id == delIdentity }
        ConfirmDialog(
            title = "Delete identity?",
            message = "Delete ${identity?.displayName() ?: "this identity"}? Connections using it will lose their identity.",
            onConfirm = { repository.deleteIdentity(delIdentity) },
            onDismiss = { deleteIdentityId = null },
        )
    }

    val delForward = deletePortForwardId
    if (delForward != null) {
        val forward = state.portForwards.firstOrNull { it.id == delForward }
        ConfirmDialog(
            title = "Delete port forward?",
            message = "Delete ${forward?.displayName() ?: "this port forward"}?",
            onConfirm = { repository.deletePortForward(delForward) },
            onDismiss = { deletePortForwardId = null },
        )
    }
}

@Composable
private fun ConnectionsTab(
    connections: List<ConnectionProfile>,
    allEmpty: Boolean,
    groups: List<com.goosessh.app.data.ConnectionGroup>,
    selectedGroupId: String?,
    onSelectGroup: (String?) -> Unit,
    identityLabels: Map<String, String>,
    groupLabels: Map<String, String>,
    onClickConnect: (ConnectionProfile) -> Unit,
    onEdit: (ConnectionProfile) -> Unit,
    onDuplicate: (ConnectionProfile) -> Unit,
    onShortcut: (ConnectionProfile) -> Unit,
    onDelete: (ConnectionProfile) -> Unit,
    onAdd: () -> Unit,
) {
    if (allEmpty) {
        EmptyState(
            icon = Icons.Default.Dns,
            title = "No connections yet",
            message = "Add your first SSH host to start connecting with one tap.",
            actionLabel = "New connection",
            onAction = onAdd,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (groups.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(
                        selected = selectedGroupId == null,
                        onClick = { onSelectGroup(null) },
                        label = { Text("All") },
                    )
                }
                items(groups, key = { it.id }) { group ->
                    FilterChip(
                        selected = selectedGroupId == group.id,
                        onClick = { onSelectGroup(group.id) },
                        label = { Text(group.name) },
                    )
                }
            }
        }

        if (connections.isEmpty()) {
            EmptyState(
                icon = Icons.Default.Dns,
                title = "No connections in this group",
                message = "Edit a connection to add it to this group, or clear the filter.",
                actionLabel = "Clear filter",
                onAction = { onSelectGroup(null) },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(connections, key = { it.id }) { connection ->
                    ConnectionCard(
                        connection = connection,
                        identityLabel = connection.identityId?.let { identityLabels[it] },
                        groupLabels = connection.groupIds.mapNotNull { groupLabels[it] },
                        onClick = { onClickConnect(connection) },
                        onEdit = { onEdit(connection) },
                        onDuplicate = { onDuplicate(connection) },
                        onShortcut = { onShortcut(connection) },
                        onDelete = { onDelete(connection) },
                    )
                }
            }
        }
    }
}

@Composable
private fun IdentityTab(
    identities: List<Identity>,
    onEdit: (Identity) -> Unit,
    onDelete: (Identity) -> Unit,
    onAdd: () -> Unit,
) {
    if (identities.isEmpty()) {
        EmptyState(
            icon = Icons.Default.Key,
            title = "No identities",
            message = "Identities store usernames, passwords and SSH keys. Create one to reuse across connections.",
            actionLabel = "New identity",
            onAction = onAdd,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    val sortedIdentities = remember(identities) {
        identities.sortedBy { it.displayName().lowercase() }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(sortedIdentities, key = { it.id }) { identity ->
            IdentityCard(
                identity = identity,
                onEdit = { onEdit(identity) },
                onDelete = { onDelete(identity) },
            )
        }
    }
}

@Composable
private fun PortForwardsTab(
    forwards: List<PortForward>,
    connectionLabels: Map<String, String>,
    onEdit: (PortForward) -> Unit,
    onShortcut: (PortForward) -> Unit,
    onDelete: (PortForward) -> Unit,
    onToggle: (PortForward, Boolean) -> Unit,
    onAdd: () -> Unit,
) {
    if (forwards.isEmpty()) {
        EmptyState(
            icon = Icons.Default.Lan,
            title = "No port forwards",
            message = "Define local, remote or dynamic SOCKS forwards and bind them to a saved connection.",
            actionLabel = "New port forward",
            onAction = onAdd,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(forwards, key = { it.id }) { forward ->
            PortForwardCard(
                forward = forward,
                connectionLabel = connectionLabels[forward.connectionId].orEmpty().ifBlank { "No connection" },
                onEdit = { onEdit(forward) },
                onShortcut = { onShortcut(forward) },
                onDelete = { onDelete(forward) },
                onToggle = { enabled -> onToggle(forward, enabled) },
            )
        }
    }
}
