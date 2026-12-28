package com.goosessh.app.plugins.history

import com.goosessh.app.ui.components.AppOutlinedTextField

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(plugin: HistoryPlugin) {
    val context = LocalContext.current
    val revision by plugin.revision.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var hostFilter by remember { mutableStateOf<String?>(null) }
    var pendingRun by remember { mutableStateOf<HistoryRecord?>(null) }
    val records = remember(revision, query, hostFilter) {
        plugin.records(query, hostFilter)
    }
    val hosts = remember(revision) { plugin.knownHosts() }
    val status = remember(revision) { plugin.statusForActiveSession() }
    val activeHost = remember(revision) { plugin.activeSessionLabel() }
    val formatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (status == null || !status.recording) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val reasons = status?.reasons?.joinToString(", ") { it.label } ?: "no authenticated session"
                Text(
                    text = "Capture paused: $reasons",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp),
                )
            }
        } else if (activeHost != null) {
            Text(
                text = "Capturing commands for $activeHost",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        AppOutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search commands (substring or fuzzy)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = hostFilter == null,
                onClick = { hostFilter = null },
                label = { Text("All hosts") },
            )
            hosts.forEach { host ->
                FilterChip(
                    selected = hostFilter == host.connectionId,
                    onClick = { hostFilter = if (hostFilter == host.connectionId) null else host.connectionId },
                    label = { Text(host.displayName) },
                )
            }
        }

        if (records.isEmpty()) {
            Text(
                text = if (query.isBlank()) "No commands recorded yet." else "No matching commands.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(records, key = { it.id }) { record ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    val inserted = plugin.insertIntoTarget(record.command, execute = false)
                                    Toast.makeText(
                                        context,
                                        if (inserted) "Inserted into terminal" else "No active terminal session",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                onLongClick = { pendingRun = record },
                            ),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = record.command,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = buildString {
                                        append(record.hostLabelNickname.ifBlank { record.hostConnectionId ?: "Unknown host" })
                                        append("  ·  ")
                                        append(formatter.format(Date(record.startedAt)))
                                        if (record.redacted) append("  ·  redacted")
                                        if (record.exitCode != null && record.exitCode != 0) {
                                            append("  ·  failed (exit ${record.exitCode})")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            text = "Tap to insert into the active terminal without running; long-press to confirm run. Capture only sees local line editing, not editable remote prompts or nested shells.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    val toRun = pendingRun
    if (toRun != null) {
        AlertDialog(
            onDismissRequest = { pendingRun = null },
            title = { Text("Run command?") },
            text = { Text(toRun.command, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)) },
            confirmButton = {
                TextButton(onClick = {
                    val ok = plugin.insertIntoTarget(toRun.command, execute = true)
                    pendingRun = null
                    Toast.makeText(
                        context,
                        if (ok) "Sent to terminal" else "No active terminal session",
                        Toast.LENGTH_SHORT,
                    ).show()
                }) { Text("Run") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRun = null }) { Text("Cancel") }
            },
        )
    }
}
