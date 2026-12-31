package com.goosessh.app.ui.screens

import com.goosessh.app.ui.components.AppOutlinedTextField

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.BiometricAuth
import com.goosessh.app.data.BiometricPromptResult
import com.goosessh.app.data.ConnectionProfile
import com.goosessh.app.ui.components.ConnectionIconBadge
import com.goosessh.app.ui.components.ConnectionIconCatalog
import com.goosessh.app.ui.components.ConnectionIconPickerDialog
import com.goosessh.app.ui.components.DropdownSelector
import com.goosessh.app.ui.components.GooseTopBar
import com.goosessh.app.ui.components.SecretTextField
import com.goosessh.app.ui.components.SectionTitle
import com.goosessh.app.ui.components.TextPromptDialog
import com.goosessh.app.ui.components.rememberBiometricAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Retained outside the screen composition so navigating to a child screen keeps the draft. */
class ConnectionEditorDraft(existing: ConnectionProfile?) {
    val nicknameState = mutableStateOf(existing?.nickname.orEmpty())
    val hostState = mutableStateOf(existing?.host.orEmpty())
    val portState = mutableStateOf((existing?.port ?: 22).toString())
    val identityIdState = mutableStateOf(existing?.identityId)
    val selectedGroupIdsState = mutableStateOf(existing?.groupIds?.toSet() ?: emptySet())
    val runSnippetIdState = mutableStateOf(existing?.runSnippetId)
    val backspaceModeState = mutableStateOf(existing?.backspaceMode ?: 0)
    val showCpuStatState = mutableStateOf(existing?.showCpuStat ?: true)
    val showRamStatState = mutableStateOf(existing?.showRamStat ?: true)
    val showLatencyStatState = mutableStateOf(existing?.showLatencyStat ?: true)
    val showLoadStatState = mutableStateOf(existing?.showLoadStat ?: false)
    val showUptimeStatState = mutableStateOf(existing?.showUptimeStat ?: false)
    val showNetworkStatState = mutableStateOf(existing?.showNetworkStat ?: false)
    val allowRemoteClipboardState = mutableStateOf(existing?.allowRemoteClipboard ?: false)
    val requireBiometricUnlockState = mutableStateOf(existing?.requireBiometricUnlock ?: false)
    val hostLockAuthGrantedState = mutableStateOf(false)
    val securityPromptBusyState = mutableStateOf(false)
    val iconKindState = mutableStateOf(existing?.iconKind ?: "default")
    val iconValueState = mutableStateOf(existing?.iconValue.orEmpty())
    val iconColorArgbState = mutableStateOf(existing?.iconColorArgb)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectionEditorScreen(
    repository: AppRepository,
    connectionId: String?,
    draft: ConnectionEditorDraft,
    onBack: () -> Unit,
    onNewIdentity: () -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val existing = remember(connectionId) {
        repository.state.value.connections.firstOrNull { it.id == connectionId }
    }
    var nickname by draft.nicknameState
    var host by draft.hostState
    var port by draft.portState
    var identityId by draft.identityIdState
    var selectedGroupIds by draft.selectedGroupIdsState
    var runSnippetId by draft.runSnippetIdState
    var backspaceMode by draft.backspaceModeState
    var showCpuStat by draft.showCpuStatState
    var showRamStat by draft.showRamStatState
    var showLatencyStat by draft.showLatencyStatState
    var showLoadStat by draft.showLoadStatState
    var showUptimeStat by draft.showUptimeStatState
    var showNetworkStat by draft.showNetworkStatState
    var allowRemoteClipboard by draft.allowRemoteClipboardState
    var requireBiometricUnlock by draft.requireBiometricUnlockState
    var hostLockAuthGranted by draft.hostLockAuthGrantedState
    var securityPromptBusy by draft.securityPromptBusyState
    var iconKind by draft.iconKindState
    var iconValue by draft.iconValueState
    var iconColorArgb by draft.iconColorArgbState
    var showIconPicker by remember { mutableStateOf(false) }
    var iconError by remember { mutableStateOf<String?>(null) }
    var showGroupPrompt by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val identity = state.identities.firstOrNull { it.id == identityId }
    val selectedSnippet = state.snippets.firstOrNull { it.id == runSnippetId }
    val context = LocalContext.current
    val fragmentActivity = context as? FragmentActivity
    val biometricAvailable = rememberBiometricAvailable(fragmentActivity)
    val scope = rememberCoroutineScope()
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    ConnectionIconCatalog.readUploadedIcon(context, uri)
                }
                result.onSuccess { icon ->
                    iconKind = icon.kind
                    iconValue = icon.value
                    if (icon.kind == "image") iconColorArgb = null
                    iconError = null
                }.onFailure { failure ->
                    iconError = failure.message ?: "Could not load icon"
                }
            }
        }
    }

    fun authenticateHostLockChange(title: String, subtitle: String, action: () -> Unit) {
        if (securityPromptBusy) return
        val activity = fragmentActivity
        if (!biometricAvailable || activity == null) {
            Toast.makeText(
                context,
                "Biometric unlock is unavailable. Set up a fingerprint or face in Android settings first.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        securityPromptBusy = true
        scope.launch {
            val result = BiometricAuth.authenticate(
                activity = activity,
                title = title,
                subtitle = subtitle,
            )
            securityPromptBusy = false
            when (result) {
                BiometricPromptResult.Success -> action()
                BiometricPromptResult.Cancelled -> Unit
                is BiometricPromptResult.Failed ->
                    Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun save() {
        if (securityPromptBusy) return
        val cleanHost = host.trim()
        val cleanPort = port.toIntOrNull()
        val cleanNickname = nickname.trim()
        when {
            cleanHost.isEmpty() -> error = "Host is required"
            cleanPort == null || cleanPort !in 1..65535 -> error = "Port must be between 1 and 65535"
            identityId == null -> error = "Choose an identity for this connection"
            else -> {
                error = null
                val profile = (existing ?: ConnectionProfile()).copy(
                    nickname = cleanNickname,
                    host = cleanHost,
                    port = cleanPort,
                    identityId = identityId,
                    groupIds = selectedGroupIds.toList(),
                    runSnippetId = runSnippetId,
                    backspaceMode = backspaceMode,
                    showCpuStat = showCpuStat,
                    showRamStat = showRamStat,
                    showLatencyStat = showLatencyStat,
                    showLoadStat = showLoadStat,
                    showUptimeStat = showUptimeStat,
                    showNetworkStat = showNetworkStat,
                    allowRemoteClipboard = allowRemoteClipboard,
                    requireBiometricUnlock = requireBiometricUnlock,
                    iconKind = iconKind,
                    iconValue = iconValue,
                    iconColorArgb = iconColorArgb,
                )
                val protectedEdit = existing?.requireBiometricUnlock == true && profile != existing
                if (protectedEdit && !hostLockAuthGranted) {
                    authenticateHostLockChange(
                        title = "Edit protected host",
                        subtitle = "Confirm biometrics to change ${existing.displayName()}",
                    ) {
                        repository.saveConnection(profile)
                        onBack()
                    }
                } else {
                    repository.saveConnection(profile)
                    onBack()
                }
            }
        }
    }

    Scaffold(
        topBar = {
            GooseTopBar(
                title = if (existing == null) "New connection" else "Edit connection",
                onBack = onBack,
                actions = {
                    TextButton(onClick = { save() }, enabled = !securityPromptBusy) { Text("Save") }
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
            SectionTitle("Connection")
            AppOutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = { Text("Nickname (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "Protocol: SSH",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AppOutlinedTextField(
                value = host,
                onValueChange = { host = it },
                label = { Text("Host / address") },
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

            SectionTitle("Icon")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConnectionIconBadge(
                    iconKind = iconKind,
                    iconValue = iconValue,
                    iconColorArgb = iconColorArgb,
                    modifier = Modifier.clickable(onClickLabel = "Change icon") { showIconPicker = true },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (iconKind) {
                            "builtin" -> "Built-in icon"
                            "emoji" -> "Emoji: $iconValue"
                            "image" -> "Uploaded image"
                            "svg" -> "Uploaded SVG"
                            else -> "Default terminal icon"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Tap the icon to pick a built-in icon, custom emoji, or upload an image/SVG.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = { showIconPicker = true }) { Text("Choose") }
            }
            iconError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            SectionTitle("Authentication")
            DropdownSelector(
                label = "Identity",
                selectedLabel = identity?.displayName() ?: "Choose an identity",
                modifier = Modifier.fillMaxWidth(),
                options = buildList {
                    add("No identity" to { identityId = null })
                    state.identities.sortedBy { it.displayName().lowercase() }.forEach { item ->
                        add(item.displayName() to { identityId = item.id })
                    }
                    add("Create new identity…" to {
                        onNewIdentity()
                    })
                },
            )
            if (identity == null) {
                Text(
                    text = "Connections authenticate through an identity. Create or select one above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val summary = buildString {
                    if (identity.username.isNotBlank()) append("User: ${identity.username}")
                    val methods = buildList {
                        if (identity.passwordText.isNotBlank()) add("password")
                        if (identity.privateKeyText.isNotBlank()) add("private key")
                    }
                    if (methods.isNotEmpty()) {
                        if (isNotEmpty()) append("  ·  ")
                        append(methods.joinToString(" + "))
                    }
                }
                if (summary.isNotBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionTitle("Groups")
            if (state.groups.isEmpty()) {
                Text(
                    text = "No groups yet. Groups let you organise connections and filter hosts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    state.groups.forEach { group ->
                        val selected = group.id in selectedGroupIds
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedGroupIds = if (selected) {
                                    selectedGroupIds - group.id
                                } else {
                                    selectedGroupIds + group.id
                                }
                            },
                            label = { Text(group.name) },
                        )
                    }
                }
            }
            OutlinedButton(onClick = { showGroupPrompt = true }) {
                Text("New group")
            }

            SectionTitle("Advanced")
            DropdownSelector(
                label = "Run snippet on connect",
                selectedLabel = selectedSnippet?.displayName() ?: "None",
                modifier = Modifier.fillMaxWidth(),
                options = buildList {
                    add("None" to { runSnippetId = null })
                    state.snippets.sortedBy { it.displayName().lowercase() }.forEach { snippet ->
                        add(snippet.displayName() to { runSnippetId = snippet.id })
                    }
                },
            )
            DropdownSelector(
                label = "Backspace mode",
                selectedLabel = if (backspaceMode == 1) "Legacy (sends ^H)" else "Default (sends DEL)",
                modifier = Modifier.fillMaxWidth(),
                options = listOf(
                    "Default (sends DEL)" to { backspaceMode = 0 },
                    "Legacy (sends ^H)" to { backspaceMode = 1 },
                ),
            )

            SectionTitle("Security")
            SettingToggleRow(
                title = "Require biometric unlock",
                subtitle = if (biometricAvailable) {
                    "Ask for fingerprint or face before opening a session to this host"
                } else {
                    "Set up a fingerprint or face unlock in Android settings first"
                },
                checked = requireBiometricUnlock,
                enabled = biometricAvailable && !securityPromptBusy,
                onCheckedChange = { enable ->
                    if (enable) {
                        requireBiometricUnlock = true
                    } else if (existing?.requireBiometricUnlock == true && !hostLockAuthGranted) {
                        authenticateHostLockChange(
                            title = "Turn off host lock",
                            subtitle = "Confirm biometrics to remove the unlock requirement for ${existing.displayName()}",
                        ) {
                            requireBiometricUnlock = false
                            hostLockAuthGranted = true
                        }
                    } else {
                        requireBiometricUnlock = false
                    }
                },
            )
            if (!biometricAvailable) {
                OutlinedButton(
                    onClick = {
                        runCatching { context.startActivity(BiometricAuth.enrollmentIntent()) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Open biometric settings") }
            }
            SettingToggleRow(
                title = "Allow remote clipboard (OSC 52)",
                subtitle = "Let programs running on this host replace your device clipboard. Off by default.",
                checked = allowRemoteClipboard,
                onCheckedChange = { allowRemoteClipboard = it },
            )

            SectionTitle("Stats for nerds")
            Text(
                text = "Optional live applets in the terminal hostname ribbon. Metrics are collected over a separate SSH exec channel using standard Linux /proc files; nothing is installed on the host.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingToggleRow(
                title = "CPU usage",
                subtitle = "Tiny sparkline from /proc/stat",
                checked = showCpuStat,
                onCheckedChange = { showCpuStat = it },
            )
            SettingToggleRow(
                title = "RAM usage",
                subtitle = "Memory use from /proc/meminfo",
                checked = showRamStat,
                onCheckedChange = { showRamStat = it },
            )
            SettingToggleRow(
                title = "Latency",
                subtitle = "End-to-end SSH round-trip time",
                checked = showLatencyStat,
                onCheckedChange = { showLatencyStat = it },
            )
            SettingToggleRow(
                title = "Load average",
                subtitle = "1-minute load average from /proc/loadavg",
                checked = showLoadStat,
                onCheckedChange = { showLoadStat = it },
            )
            SettingToggleRow(
                title = "Uptime",
                subtitle = "Remote uptime from /proc/uptime",
                checked = showUptimeStat,
                onCheckedChange = { showUptimeStat = it },
            )
            SettingToggleRow(
                title = "Network throughput",
                subtitle = "Combined RX/TX rate from /proc/net/dev",
                checked = showNetworkStat,
                onCheckedChange = { showNetworkStat = it },
            )

            error?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showIconPicker) {
        ConnectionIconPickerDialog(
            iconKind = iconKind,
            iconValue = iconValue,
            iconColorArgb = iconColorArgb,
            onChange = { kind, value, color ->
                iconKind = kind
                iconValue = value
                iconColorArgb = color
                iconError = null
            },
            onPickImage = {
                iconPicker.launch(arrayOf("image/*", "image/svg+xml"))
            },
            onDismiss = { showIconPicker = false },
        )
    }

    if (showGroupPrompt) {
        TextPromptDialog(
            title = "New group",
            label = "Group name",
            onConfirm = { name ->
                repository.addGroup(name)?.let { group ->
                    selectedGroupIds = selectedGroupIds + group.id
                }
            },
            onDismiss = { showGroupPrompt = false },
        )
    }
}


@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            enabled = enabled,
        )
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
