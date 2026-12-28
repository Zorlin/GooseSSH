package com.goosessh.app.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.GooseApp
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.BiometricAuth
import com.goosessh.app.data.BiometricPromptResult
import com.goosessh.app.data.Secret
import com.goosessh.app.ui.components.BackupPassphraseDialog
import com.goosessh.app.ui.components.ConfirmDialog
import com.goosessh.app.ui.components.DropdownSelector
import com.goosessh.app.ui.components.GooseTopBar
import com.goosessh.app.ui.components.SectionTitle
import com.goosessh.app.ui.components.rememberBiometricAvailable
import com.goosessh.app.ui.terminal.terminalFontById
import com.goosessh.app.ui.terminal.terminalFontOptions
import com.goosessh.app.ui.terminal.terminalPalettes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    repository: AppRepository,
    onBack: () -> Unit,
    onManageKnownHosts: () -> Unit = {},
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val settings = state.settings
    val context = LocalContext.current
    val app = context.applicationContext as GooseApp
    val fragmentActivity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    var confirmClearHosts by remember { mutableStateOf(false) }
    var showExportPassphrase by remember { mutableStateOf(false) }
    var showImportPassphrase by remember { mutableStateOf(false) }
    var backupBusy by remember { mutableStateOf(false) }
    var backupError by remember { mutableStateOf<String?>(null) }
    var pendingBackupJson by remember { mutableStateOf<String?>(null) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var appLockBusy by remember { mutableStateOf(false) }
    val biometricAvailable = rememberBiometricAvailable(fragmentActivity)
    val pluginHost = app.plugins
    val pluginUi by pluginHost.uiState.collectAsStateWithLifecycle()

    fun setAppLockEnabled(enable: Boolean) {
        if (appLockBusy) return
        val activity = fragmentActivity
        if (!biometricAvailable || activity == null) {
            Toast.makeText(context, "Set up a fingerprint or face unlock first", Toast.LENGTH_SHORT).show()
            return
        }
        appLockBusy = true
        scope.launch {
            val result = BiometricAuth.authenticate(
                activity = activity,
                title = if (enable) "Enable app lock" else "Disable app lock",
                subtitle = if (enable) {
                    "Confirm biometrics to protect GooseSSH"
                } else {
                    "Confirm biometrics to turn off app lock"
                },
            )
            appLockBusy = false
            when (result) {
                BiometricPromptResult.Success -> {
                    repository.saveSettings(
                        repository.state.value.settings.copy(appLockEnabled = enable),
                    )
                    app.appLock.syncEnabled(enable)
                    Toast.makeText(
                        context,
                        if (enable) "App lock enabled" else "App lock disabled",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                BiometricPromptResult.Cancelled -> Unit
                is BiometricPromptResult.Failed ->
                    Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val json = pendingBackupJson
        pendingBackupJson = null
        if (uri != null && json != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
                            ?: error("Could not open output stream")
                    }
                }.onSuccess {
                    Toast.makeText(context, "Encrypted backup exported", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    backupError = "Export failed: ${it.message ?: "unknown error"}"
                    Toast.makeText(context, backupError, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
            backupError = null
            showImportPassphrase = true
        }
    }

    fun exportBackup(passphrase: String) {
        showExportPassphrase = false
        backupError = null
        backupBusy = true
        scope.launch {
            val result = runCatching {
                val lockedIdentities = repository.state.value.identities
                    .filter { it.privateKey is Secret.BiometricLocked }
                val unlockedKeys = mutableMapOf<String, String>()
                if (lockedIdentities.isNotEmpty()) {
                    val hostActivity = fragmentActivity
                        ?: error("Biometric unlock is unavailable in this context")
                    for (identity in lockedIdentities) {
                        val ciphertext = (identity.privateKey as Secret.BiometricLocked).ciphertext
                        val plaintext = app.biometricCipher.decrypt(hostActivity, ciphertext).getOrThrow()
                        unlockedKeys[identity.id] = plaintext
                    }
                }
                withContext(Dispatchers.Default) {
                    repository.createEncryptedBackup(passphrase, unlockedKeys)
                }
            }
            backupBusy = false
            result.onSuccess { json ->
                pendingBackupJson = json
                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                createBackupLauncher.launch("goosessh-backup-$stamp.json")
            }.onFailure {
                backupError = "Export failed: ${it.message ?: "unknown error"}"
                Toast.makeText(context, backupError, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun importBackup(passphrase: String) {
        val uri = pendingImportUri
        if (uri == null) {
            showImportPassphrase = false
            backupError = "No backup file selected"
            return
        }
        showImportPassphrase = false
        backupError = null
        backupBusy = true
        scope.launch {
            val result = runCatching {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Could not open backup file")
                }
                repository.restoreEncryptedBackup(
                    passphrase = passphrase,
                    envelope = text,
                    protectBiometricKey = { plaintext ->
                        val hostActivity = fragmentActivity
                        if (hostActivity == null) {
                            Result.failure(IllegalStateException("Biometric unlock is unavailable in this context"))
                        } else {
                            app.biometricCipher.encrypt(hostActivity, plaintext)
                        }
                    },
                    deviceBoundKeyAvailable = { alias -> app.deviceBoundKeys.hasKey(alias) },
                )
            }
            backupBusy = false
            pendingImportUri = null
            result.onSuccess { restore ->
                app.biometricUnlockCache.clear()
                val restored = repository.state.value.settings
                val notes = mutableListOf<String>()
                if (restore.biometricKeysRestored > 0) {
                    notes += if (restore.biometricKeysRestored == 1) {
                        "1 biometric-protected key was re-locked"
                    } else {
                        "${restore.biometricKeysRestored} biometric-protected keys were re-locked"
                    }
                }
                if (restore.unavailableDeviceBoundKeys > 0) {
                    notes += if (restore.unavailableDeviceBoundKeys == 1) {
                        "1 device-bound key is not available on this device and was skipped"
                    } else {
                        "${restore.unavailableDeviceBoundKeys} device-bound keys are not available on this device and were skipped"
                    }
                }
                if (restored.appLockEnabled && !biometricAvailable) {
                    repository.saveSettings(restored.copy(appLockEnabled = false))
                    app.appLock.syncEnabled(false)
                    notes += "App lock was disabled because biometrics are unavailable on this device"
                }
                val message = if (notes.isEmpty()) {
                    "Encrypted backup imported"
                } else {
                    "Encrypted backup imported. ${notes.joinToString(". ")}."
                }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }.onFailure {
                backupError = "Import failed: ${it.message ?: "unknown error"}"
                Toast.makeText(context, backupError, Toast.LENGTH_LONG).show()
            }
        }
    }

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

            SectionTitle("Backup")
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Encrypted backup", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Export a passphrase-encrypted copy of connections, identities, snippets, known hosts, port forwards and settings. Import replaces all current GooseSSH data.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Biometric-protected keys require unlocking to export and are re-locked with biometrics on import. Device-bound keys never leave this device's Keystore: a backup only stores a pointer to the alias, so they can only be restored on the same device while that key still exists; otherwise they are skipped with a warning.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                backupError = null
                                showExportPassphrase = true
                            },
                            enabled = !backupBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Export")
                        }
                        OutlinedButton(
                            onClick = {
                                backupError = null
                                openBackupLauncher.launch(
                                    arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"),
                                )
                            },
                            enabled = !backupBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Import")
                        }
                    }
                    backupError?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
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
                    ToggleRow(
                        title = "App lock",
                        subtitle = if (biometricAvailable) {
                            "Require fingerprint or face unlock when opening or returning to GooseSSH"
                        } else {
                            "Set up a fingerprint or face unlock in Android settings first"
                        },
                        checked = settings.appLockEnabled,
                        enabled = biometricAvailable && !appLockBusy,
                        onChange = { enable -> setAppLockEnabled(enable) },
                    )
                    if (!biometricAvailable) {
                        OutlinedButton(
                            onClick = {
                                runCatching { context.startActivity(BiometricAuth.enrollmentIntent()) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Open biometric settings") }
                    }
                    if (settings.appLockEnabled) {
                        DropdownSelector(
                            label = "Auto-lock after",
                            selectedLabel = when (settings.lockAfterMinutes) {
                                0 -> "Immediately"
                                1 -> "1 minute"
                                5 -> "5 minutes"
                                15 -> "15 minutes"
                                else -> "${settings.lockAfterMinutes} minutes"
                            },
                            modifier = Modifier.fillMaxWidth(),
                            options = listOf(
                                0 to "Immediately",
                                1 to "1 minute",
                                5 to "5 minutes",
                                15 to "15 minutes",
                            ).map { (minutes, label) ->
                                label to { repository.saveSettings(settings.copy(lockAfterMinutes = minutes)) }
                            },
                        )
                        OutlinedButton(
                            onClick = { app.appLock.lockNow() },
                            enabled = !appLockBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Lock now") }
                    }
                    ToggleRow(
                        title = "Hide content in recent apps",
                        subtitle = "Blocks screenshots and recent-app previews (FLAG_SECURE)",
                        checked = settings.hideInRecents,
                        onChange = { repository.saveSettings(settings.copy(hideInRecents = it)) },
                    )
                    Spacer(Modifier.height(8.dp))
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

            SectionTitle("Plugins")
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (pluginUi.plugins.isEmpty()) {
                        Text(
                            text = "No plugins registered.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        pluginUi.plugins.forEach { summary ->
                            ToggleRow(
                                title = summary.manifest.displayName,
                                subtitle = buildString {
                                    append("v${summary.manifest.version}")
                                    if (summary.manifest.description.isNotBlank()) {
                                        append(" · ${summary.manifest.description}")
                                    }
                                },
                                checked = summary.enabled,
                                onChange = { enabled ->
                                    pluginHost.setEnabled(summary.manifest.id, enabled)
                                },
                            )
                        }
                    }
                }
            }
            pluginUi.settingsSections.forEach { registered ->
                SectionTitle(registered.section.title)
                registered.section.content()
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

    if (showExportPassphrase) {
        BackupPassphraseDialog(
            title = "Export encrypted backup",
            message = "Choose a passphrase to encrypt this backup. You will need it to restore it on any device. Biometric-protected keys prompt for biometrics during export and are re-locked with biometrics on import. Device-bound keys cannot leave their hardware: only a same-device pointer is stored, so they restore only on this device while the Keystore key exists.",
            confirmLabel = "Export",
            requireConfirm = true,
            busy = backupBusy,
            error = null,
            onDismiss = { if (!backupBusy) showExportPassphrase = false },
            onConfirm = { passphrase -> exportBackup(passphrase) },
        )
    }

    if (showImportPassphrase) {
        BackupPassphraseDialog(
            title = "Import encrypted backup",
            message = "Enter the backup passphrase. Importing replaces all current GooseSSH connections, identities, snippets, known hosts, port forwards and settings. Biometric-protected keys will prompt for biometrics so they keep their protection; device-bound keys from another device cannot be restored.",
            confirmLabel = "Import",
            requireConfirm = false,
            busy = backupBusy,
            error = backupError,
            onDismiss = {
                if (!backupBusy) {
                    showImportPassphrase = false
                    pendingImportUri = null
                }
            },
            onConfirm = { passphrase -> importBackup(passphrase) },
        )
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
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onChange,
            )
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
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
