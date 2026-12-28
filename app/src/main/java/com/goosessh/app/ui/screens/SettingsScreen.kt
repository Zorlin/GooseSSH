package com.goosessh.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.data.AppRepository
import com.goosessh.app.ui.components.ConfirmDialog
import com.goosessh.app.ui.components.DropdownSelector
import com.goosessh.app.ui.components.GooseTopBar
import com.goosessh.app.ui.components.SectionTitle
import com.goosessh.app.ui.terminal.terminalFontById
import com.goosessh.app.ui.terminal.terminalFontOptions
import com.goosessh.app.ui.terminal.terminalPalettes
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    repository: AppRepository,
    onBack: () -> Unit,
    onManageKnownHosts: () -> Unit = {},
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val settings = state.settings
    var confirmClearHosts by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { GooseTopBar(title = "Settings", onBack = onBack) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle("Appearance")
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DropdownSelector(
                        label = "App theme",
                        selectedLabel = when (settings.themeMode) {
                            1 -> "Light"
                            2 -> "Dark"
                            else -> "Follow system"
                        },
                        modifier = Modifier.fillMaxWidth(),
                        options = listOf(
                            "Follow system" to { repository.saveSettings(settings.copy(themeMode = 0)) },
                            "Light" to { repository.saveSettings(settings.copy(themeMode = 1)) },
                            "Dark" to { repository.saveSettings(settings.copy(themeMode = 2)) },
                        ),
                    )
                    DropdownSelector(
                        label = "Terminal color scheme",
                        selectedLabel = terminalPalettes.firstOrNull { it.id == settings.terminalThemeId }?.displayName
                            ?: "Dark",
                        modifier = Modifier.fillMaxWidth(),
                        options = terminalPalettes.map { palette ->
                            palette.displayName to {
                                repository.saveSettings(settings.copy(terminalThemeId = palette.id))
                            }
                        },
                    )
                    DropdownSelector(
                        label = "Terminal font",
                        selectedLabel = terminalFontById(settings.terminalFontId).displayName,
                        modifier = Modifier.fillMaxWidth(),
                        options = terminalFontOptions.map { font ->
                            font.displayName to {
                                repository.saveSettings(settings.copy(terminalFontId = font.id))
                            }
                        },
                    )
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Terminal font size",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "${settings.terminalFontSizeSp} sp",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = settings.terminalFontSizeSp.toFloat(),
                            onValueChange = { value ->
                                repository.saveSettings(
                                    settings.copy(terminalFontSizeSp = value.roundToInt().coerceIn(8, 24)),
                                )
                            },
                            valueRange = 8f..24f,
                            steps = 15,
                        )
                    }
                }
            }

            SectionTitle("Terminal keyboard")
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    ToggleRow(
                        title = "Show extra-key strip",
                        subtitle = "Esc, Ctrl, Alt, arrows, Tab and function keys",
                        checked = settings.showExtraKeys,
                        onChange = { repository.saveSettings(settings.copy(showExtraKeys = it)) },
                    )
                    ToggleRow(
                        title = "Place extra keys above terminal",
                        subtitle = "Otherwise they sit below the terminal",
                        checked = settings.extraKeysAbove,
                        enabled = settings.showExtraKeys,
                        onChange = { repository.saveSettings(settings.copy(extraKeysAbove = it)) },
                    )
                    DropdownSelector(
                        label = "Terminal bell",
                        selectedLabel = when (settings.bellMode) {
                            1 -> "Vibrate"
                            2 -> "Notification"
                            else -> "Off"
                        },
                        modifier = Modifier.fillMaxWidth(),
                        options = listOf(
                            "Off" to { repository.saveSettings(settings.copy(bellMode = 0)) },
                            "Vibrate" to { repository.saveSettings(settings.copy(bellMode = 1)) },
                            "Notification" to { repository.saveSettings(settings.copy(bellMode = 2)) },
                        ),
                    )
                    DropdownSelector(
                        label = "Right Alt key",
                        selectedLabel = if (settings.rightAltMode == 1) "Meta (Esc prefix)" else "Character modifier (AltGr)",
                        modifier = Modifier.fillMaxWidth(),
                        options = listOf(
                            "Character modifier (AltGr)" to { repository.saveSettings(settings.copy(rightAltMode = 0)) },
                            "Meta (Esc prefix)" to { repository.saveSettings(settings.copy(rightAltMode = 1)) },
                        ),
                    )
                    DropdownSelector(
                        label = "Scrollback lines",
                        selectedLabel = settings.scrollbackLines.toString(),
                        modifier = Modifier.fillMaxWidth(),
                        options = listOf(1000, 2500, 5000, 10000, 20000, 50000).map { lines ->
                            lines.toString() to { repository.saveSettings(settings.copy(scrollbackLines = lines)) }
                        },
                    )
                }
            }

            SectionTitle("Security")
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Known hosts",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "${state.knownHosts.size} pinned server key(s). Manage individual hosts or clear them all to approve servers again on next connect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onManageKnownHosts() },
                            enabled = state.knownHosts.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        ) {
                            Text("Manage known hosts", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { confirmClearHosts = true },
                            enabled = state.knownHosts.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        ) {
                            Text("Clear all", maxLines = 1)
                        }
                    }
                }
            }

            SectionTitle("About")
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("GooseSSH", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Modern Android SSH client — a rescue of the original JuiceSSH 3.2.2.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Version 0.1.0 · SSH via ConnectBot sshlib · terminal via ConnectBot termlib (Apache 2.0)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "https://github.com/Zorlin/GooseSSH",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmClearHosts) {
        ConfirmDialog(
            title = "Clear known hosts?",
            message = "You will be prompted to accept every server host key again on the next connection.",
            confirmLabel = "Clear",
            onConfirm = { repository.clearKnownHosts() },
            onDismiss = { confirmClearHosts = false },
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
