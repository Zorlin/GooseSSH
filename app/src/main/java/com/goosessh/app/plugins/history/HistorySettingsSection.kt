package com.goosessh.app.plugins.history

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.ui.components.ConfirmDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistorySettingsSection(plugin: HistoryPlugin) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by plugin.revision.collectAsStateWithLifecycle()
    val settings = remember(revision) { plugin.settingsSnapshot() }
    val hosts = remember(revision) { plugin.knownHosts() }
    val status = remember(revision) { plugin.statusForActiveSession() }
    var exportPreview by remember { mutableStateOf<HistorySanitizePreview?>(null) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    val createExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val json = pendingExportJson
        pendingExportJson = null
        if (uri != null && json != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
                            ?: error("Could not open output stream")
                    }
                }.onSuccess {
                    Toast.makeText(context, "History exported", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "Export failed: ${it.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val openImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: error("Could not open backup file")
                        plugin.importJson(text)
                    }
                }.onSuccess { result ->
                    Toast.makeText(
                        context,
                        "Imported ${result.imported}, skipped ${result.skipped} duplicates",
                        Toast.LENGTH_LONG,
                    ).show()
                }.onFailure {
                    Toast.makeText(context, "Import failed: ${it.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { plugin.setCaptureEnabled(!settings.captureEnabled) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Capture commands", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Record command lines from authenticated sessions only when the terminal echoes them; secrets are redacted before saving and existing history is swept automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.captureEnabled,
                    onCheckedChange = { plugin.setCaptureEnabled(it) },
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { plugin.setManualPaused(!settings.manualPaused) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pause capture", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Temporarily stop recording without changing the ready state.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.manualPaused,
                    onCheckedChange = { plugin.setManualPaused(it) },
                )
            }
            Text(
                text = if (status == null || !status.recording) {
                    "Capture paused: " + (status?.reasons?.joinToString(", ") { it.label } ?: "no authenticated session")
                } else {
                    "Capture active"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (status?.recording == true) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )

            Spacer(Modifier.height(4.dp))
            Text("Per-host opt-out", style = MaterialTheme.typography.labelLarge)
            if (hosts.isEmpty()) {
                Text(
                    "No hosts configured.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                hosts.forEach { host ->
                    val optedOut = host.connectionId in settings.optedOutHostIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { plugin.setHostOptedOut(host.connectionId, !optedOut) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = optedOut,
                            onCheckedChange = { plugin.setHostOptedOut(host.connectionId, it) },
                        )
                        Spacer(Modifier.width(4.dp))
                        Column {
                            Text(host.displayName, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                host.host,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            OutlinedButton(
                onClick = { plugin.openHistoryScreen() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open command history") }
            OutlinedButton(
                onClick = { exportPreview = plugin.sanitizePreview() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Review & export JSON") }
            OutlinedButton(
                onClick = { openImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Import JSON") }
            OutlinedButton(
                onClick = { confirmClear = true },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Clear history") }
        }
    }

    val preview = exportPreview
    if (preview != null) {
        AlertDialog(
            onDismissRequest = { exportPreview = null },
            title = { Text("Review history export") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Exporting ${preview.records.size} commands as versioned JSON. " +
                            "Review pass redacted ${preview.changedCount} additional secret-like value(s). " +
                            "Redaction is best-effort; review before sharing.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val sample = preview.records.take(8).joinToString("\n") { record ->
                        "${record.hostLabelNickname.ifBlank { "host" }}: ${record.command.take(160)}"
                    }
                    Text(
                        sample.ifBlank { "Nothing to export." },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    exportPreview = null
                    val json = runCatching { plugin.exportJson() }.getOrNull()
                    if (json != null) {
                        pendingExportJson = json
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                        createExportLauncher.launch("goosessh-history-$stamp.json")
                    } else {
                        Toast.makeText(context, "Export failed", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Export") }
            },
            dismissButton = {
                TextButton(onClick = { exportPreview = null }) { Text("Cancel") }
            },
        )
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "Clear command history?",
            message = "All locally stored command history will be permanently deleted.",
            confirmLabel = "Clear",
            onConfirm = {
                plugin.clearHistory()
                confirmClear = false
                Toast.makeText(context, "History cleared", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { confirmClear = false },
        )
    }
}
