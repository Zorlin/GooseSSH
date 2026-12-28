package com.goosessh.app.ui.screens

import com.goosessh.app.ui.components.AppOutlinedTextField

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.PortForward
import com.goosessh.app.data.PortForwardMode
import com.goosessh.app.ui.components.DropdownSelector
import com.goosessh.app.ui.components.GooseTopBar
import com.goosessh.app.ui.components.SectionTitle

@Composable
fun PortForwardEditorScreen(
    repository: AppRepository,
    portForwardId: String?,
    onBack: () -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val existing = remember(portForwardId) {
        repository.state.value.portForwards.firstOrNull { it.id == portForwardId }
    }
    var name by remember(portForwardId) { mutableStateOf(existing?.name.orEmpty()) }
    var connectionId by remember(portForwardId) { mutableStateOf(existing?.connectionId.orEmpty()) }
    var mode by remember(portForwardId) { mutableStateOf(existing?.mode ?: PortForwardMode.LOCAL) }
    var localPort by remember(portForwardId) { mutableStateOf((existing?.localPort ?: 8080).toString()) }
    var remoteHost by remember(portForwardId) { mutableStateOf(existing?.remoteHost ?: "localhost") }
    var remotePort by remember(portForwardId) { mutableStateOf((existing?.remotePort ?: 80).toString()) }
    var openInBrowser by remember(portForwardId) { mutableStateOf(existing?.openInBrowser ?: false) }
    var error by remember { mutableStateOf<String?>(null) }

    val connectionLabel = state.connections.firstOrNull { it.id == connectionId }
        ?.let { "${it.displayName()} (${it.endpoint()})" }
        ?: "Choose a connection"

    fun save() {
        val lp = localPort.toIntOrNull()
        val rp = remotePort.toIntOrNull()
        when {
            connectionId.isBlank() -> error = "Choose the connection that will carry this tunnel"
            lp == null || lp !in 1..65535 -> error = "Local port must be between 1 and 65535"
            mode != PortForwardMode.DYNAMIC && (rp == null || rp !in 1..65535) -> error = "Destination port must be between 1 and 65535"
            else -> {
                error = null
                val forward = (existing ?: PortForward()).copy(
                    name = name.trim(),
                    connectionId = connectionId,
                    mode = mode,
                    localPort = lp,
                    remoteHost = remoteHost.trim().ifBlank { "localhost" },
                    remotePort = rp ?: 80,
                    openInBrowser = openInBrowser,
                )
                repository.savePortForward(forward)
                onBack()
            }
        }
    }

    Scaffold(
        topBar = {
            GooseTopBar(
                title = if (existing == null) "New port forward" else "Edit port forward",
                onBack = onBack,
                actions = {
                    TextButton(onClick = { save() }) { Text("Save") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle("Port forward")
            AppOutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownSelector(
                label = "Connection",
                selectedLabel = connectionLabel,
                modifier = Modifier.fillMaxWidth(),
                options = if (state.connections.isEmpty()) {
                    listOf("No saved connections" to {})
                } else {
                    state.connections.map { c ->
                        "${c.displayName()} (${c.endpoint()})" to { connectionId = c.id }
                    }
                },
            )
            DropdownSelector(
                label = "Mode",
                selectedLabel = mode.label,
                modifier = Modifier.fillMaxWidth(),
                options = PortForwardMode.entries.map { m -> m.label to { mode = m } },
            )
            AppOutlinedTextField(
                value = localPort,
                onValueChange = { input -> localPort = input.filter { it.isDigit() }.take(5) },
                label = { Text(if (mode == PortForwardMode.LOCAL) "Local port" else "Remote port") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            if (mode != PortForwardMode.DYNAMIC) {
                AppOutlinedTextField(
                    value = remoteHost,
                    onValueChange = { remoteHost = it },
                    label = { Text("Destination host") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                AppOutlinedTextField(
                    value = remotePort,
                    onValueChange = { input -> remotePort = input.filter { it.isDigit() }.take(5) },
                    label = { Text("Destination port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    text = "Dynamic mode exposes a local SOCKS5 proxy on the chosen port.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (mode == PortForwardMode.LOCAL) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = openInBrowser, onCheckedChange = { openInBrowser = it })
                    Text("Open in browser when connected")
                }
            }
            Text(
                text = "Tunnels are stored with your connection and will be activated when the bound SSH session is running.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
