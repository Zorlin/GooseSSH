package com.goosessh.app.ui.screens

import com.goosessh.app.ui.components.AppOutlinedTextField

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.GooseApp
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.BiometricAuth
import com.goosessh.app.data.Identity
import com.goosessh.app.data.KeyAlgorithm
import com.goosessh.app.data.KeyProtectionLevel
import com.goosessh.app.data.Secret
import com.goosessh.app.data.isBiometricLocked
import com.goosessh.app.data.isConfigured
import com.goosessh.app.data.isUnreadable
import com.goosessh.app.data.mergeEditedSecret
import com.goosessh.app.ui.components.DropdownSelector
import com.goosessh.app.ui.components.GooseTopBar
import com.goosessh.app.ui.components.SecretTextField
import com.goosessh.app.ui.components.SectionTitle
import com.goosessh.app.ui.components.rememberBiometricAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IdentityEditorScreen(
    repository: AppRepository,
    identityId: String?,
    onBack: () -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val existing = remember(identityId) {
        repository.state.value.identities.firstOrNull { it.id == identityId }
    }
    var nickname by remember(identityId) { mutableStateOf(existing?.nickname.orEmpty()) }
    var username by remember(identityId) { mutableStateOf(existing?.username.orEmpty()) }
    var password by remember(identityId) { mutableStateOf(existing?.passwordText.orEmpty()) }
    var privateKey by remember(identityId) { mutableStateOf(existing?.privateKeyText.orEmpty()) }
    var passphrase by remember(identityId) { mutableStateOf(existing?.passphraseText.orEmpty()) }
    var publicKey by remember(identityId) { mutableStateOf(existing?.publicKey.orEmpty()) }
    var generating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val app = context.applicationContext as GooseApp
    val activity = context as? FragmentActivity
    val biometricAvailable = rememberBiometricAvailable(activity)
    var lockedPrivateKey by remember(identityId) {
        mutableStateOf(existing?.privateKey as? Secret.BiometricLocked)
    }
    var deviceBoundKey by remember(identityId) {
        mutableStateOf(existing?.privateKey as? Secret.DeviceBound)
    }
    val existingProtection = when (existing?.privateKey) {
        is Secret.DeviceBound -> KeyProtectionLevel.DEVICE_BOUND
        is Secret.BiometricLocked -> KeyProtectionLevel.BIOMETRIC
        else -> KeyProtectionLevel.STANDARD
    }
    var keyAlgorithm by remember {
        mutableStateOf(
            if (existingProtection == KeyProtectionLevel.DEVICE_BOUND) {
                KeyAlgorithm.ECDSA_P256
            } else {
                KeyAlgorithm.ED25519
            },
        )
    }
    var keyProtection by remember(identityId) { mutableStateOf(existingProtection) }
    var protectionEnabled by remember(identityId) {
        mutableStateOf(existingProtection != KeyProtectionLevel.STANDARD)
    }
    val existingDeviceBound = existing?.privateKey is Secret.DeviceBound
    val existingBiometricLocked = existing?.privateKey is Secret.BiometricLocked
    var exportAction by remember { mutableStateOf<String?>(null) }
    var showLockKeyDialog by remember { mutableStateOf(false) }
    var showPasteKeyDialog by remember { mutableStateOf(false) }
    var pastedKeyText by remember { mutableStateOf("") }
    var showGenerateKeyDialog by remember { mutableStateOf(false) }
    var lockingKey by remember { mutableStateOf(false) }
    val keyFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { text ->
                if (!text.isNullOrBlank()) {
                    privateKey = text.trim()
                    lockedPrivateKey = null
                    deviceBoundKey = null
                    error = null
                } else {
                    error = "Selected file is empty"
                }
            }.onFailure {
                error = "Could not read key file: ${it.message ?: "unknown error"}"
            }
        }
    }

    fun showDeviceBoundLockedToast() {
        Toast.makeText(
            context,
            "Device-bound keys can't change.\nGenerate a new key to switch.",
            Toast.LENGTH_LONG,
        ).show()
    }

    fun updateProtectionEnabled(enabled: Boolean) {
        if (existingDeviceBound) {
            showDeviceBoundLockedToast()
            return
        }
        if (existingBiometricLocked && !enabled) {
            Toast.makeText(
                context,
                "Protected keys can't downgrade.\nReplace the key to change.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        protectionEnabled = enabled
        if (enabled) {
            if (keyProtection == KeyProtectionLevel.STANDARD) {
                keyProtection = KeyProtectionLevel.BIOMETRIC
            }
        } else {
            keyProtection = KeyProtectionLevel.STANDARD
        }
    }

    fun lockKeyWithBiometrics() {
        if (lockingKey || generating) return
        val key = privateKey.trim()
        if (key.isBlank()) {
            error = "Enter or generate a private key first"
            return
        }
        val hostActivity = activity
        if (!biometricAvailable || hostActivity == null) {
            error = "No strong biometrics are enrolled on this device"
            return
        }
        error = null
        lockingKey = true
        scope.launch {
            val result = app.biometricCipher.encrypt(hostActivity, key)
            lockingKey = false
            result.onSuccess { ciphertext ->
                privateKey = ""
                lockedPrivateKey = Secret.BiometricLocked(ciphertext)
                deviceBoundKey = null
                Toast.makeText(context, "Private key locked — tap Save to apply", Toast.LENGTH_SHORT).show()
            }.onFailure { failure ->
                error = "Biometric lock failed: ${failure.message ?: "unknown error"}"
            }
        }
    }

    fun save() {
        val cleanUsername = username.trim()
        if (cleanUsername.isEmpty()) {
            error = "Username is required"
            return
        }
        if (keyProtection == KeyProtectionLevel.DEVICE_BOUND && deviceBoundKey == null) {
            error = "Device bound keys must be generated on this device. Tap \"Generate key\" to replace this key."
            return
        }
        if (privateKey.isNotBlank()) {
            when (keyProtection) {
                KeyProtectionLevel.STANDARD -> Unit
                KeyProtectionLevel.BIOMETRIC -> {
                    error = "Private keys must be Biometric protected before saving. Tap \"Lock with biometrics\"."
                    return
                }
                KeyProtectionLevel.DEVICE_BOUND -> {
                    error = "Device bound keys must be generated on this device. Tap \"Generate key\" to replace this key."
                    return
                }
            }
        }
        error = null
        val privateKeySecret = when {
            privateKey.isNotBlank() -> Secret.Available(privateKey.trim())
            lockedPrivateKey != null -> lockedPrivateKey!!
            deviceBoundKey != null -> deviceBoundKey!!
            else -> mergeEditedSecret(existing?.privateKey ?: Secret.Absent, "")
        }
        val identity = (existing ?: Identity()).copy(
            nickname = nickname.trim(),
            username = cleanUsername,
            password = mergeEditedSecret(existing?.password ?: Secret.Absent, password),
            privateKey = privateKeySecret,
            passphrase = mergeEditedSecret(existing?.passphrase ?: Secret.Absent, passphrase),
            publicKey = publicKey.trim(),
        )
        val oldDeviceAlias = (existing?.privateKey as? Secret.DeviceBound)?.alias
        repository.saveIdentity(identity)
        val newDeviceAlias = (identity.privateKey as? Secret.DeviceBound)?.alias
        if (oldDeviceAlias != null && oldDeviceAlias != newDeviceAlias) {
            runCatching { app.deviceBoundKeys.delete(oldDeviceAlias) }
        }
        onBack()
    }

    fun generateKey() {
        error = null
        generating = true
        scope.launch {
            when (keyProtection) {
                KeyProtectionLevel.STANDARD -> {
                    runCatching { repository.generateKeyPair(keyAlgorithm) }
                        .onSuccess { (privatePem, publicLine) ->
                            privateKey = privatePem
                            lockedPrivateKey = null
                            deviceBoundKey = null
                            publicKey = publicLine
                            passphrase = ""
                            error = null
                        }
                        .onFailure {
                            error = "Key generation failed: ${it.message ?: "unknown error"}"
                        }
                }
                KeyProtectionLevel.DEVICE_BOUND -> {
                    withContext(Dispatchers.IO) {
                        app.deviceBoundKeys.generate(keyAlgorithm)
                    }
                        .onSuccess { generated ->
                            privateKey = ""
                            lockedPrivateKey = null
                            deviceBoundKey = Secret.DeviceBound(generated.alias)
                            publicKey = generated.publicKeyLine
                            passphrase = ""
                            error = null
                        }
                        .onFailure {
                            error = "Device-bound key generation failed: ${it.message ?: "unknown error"}"
                        }
                }
                KeyProtectionLevel.BIOMETRIC -> {
                    runCatching { repository.generateKeyPair(keyAlgorithm) }
                        .onSuccess { (privatePem, publicLine) ->
                            if (!biometricAvailable) {
                                error = "No strong biometrics are enrolled on this device"
                            } else if (activity == null) {
                                error = "Biometric unlock is unavailable in this context"
                            } else {
                                val encrypted = app.biometricCipher.encrypt(activity, privatePem)
                                encrypted.onSuccess { ciphertext ->
                                    privateKey = ""
                                    lockedPrivateKey = Secret.BiometricLocked(ciphertext)
                                    deviceBoundKey = null
                                    publicKey = publicLine
                                    passphrase = ""
                                    error = null
                                }.onFailure {
                                    error = "Biometric protection failed: ${it.message ?: "unknown error"}"
                                }
                            }
                        }
                        .onFailure {
                            error = "Key generation failed: ${it.message ?: "unknown error"}"
                        }
                }
            }
            generating = false
        }
    }

    Scaffold(
        topBar = {
            GooseTopBar(
                title = if (existing == null) "New identity" else "Edit identity",
                onBack = onBack,
                actions = {
                    TextButton(onClick = { save() }, enabled = !lockingKey && !generating) { Text("Save") }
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
            SectionTitle("Identity")
            AppOutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = { Text("Nickname (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            AppOutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Username") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            SectionTitle("Credentials")
            SecretTextField(
                value = password,
                onValueChange = { password = it },
                label = "Password (optional)",
            )
            Text(
                text = "Stored encrypted on this device with Android Keystore.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (existing?.let { it.password.isUnreadable || it.privateKey.isUnreadable || it.passphrase.isUnreadable } == true) {
                Text(
                    text = "Some saved credentials could not be decrypted on this device. Leave those fields blank to keep the existing ciphertext, or enter replacements.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            SectionTitle("Private key")
            if (deviceBoundKey != null) {
                Text(
                    text = "Device-bound key: SSH signing happens inside this device's secure hardware (Android Keystore, StrongBox where available). It cannot be copied, exported, or included in backups.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else if (lockedPrivateKey != null) {
                Text(
                    text = "Biometric protected: unlock with fingerprint or face whenever this key is used. It cannot be copied or shared; the only export path is a full encrypted backup, which prompts for biometrics and the backup passphrase.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else if (privateKey.isNotBlank()) {
                when (keyProtection) {
                    KeyProtectionLevel.STANDARD -> {
                        Text(
                            text = "Standard key: encrypted at rest on this device, no fingerprint prompt when using it; copy/share and encrypted backups are allowed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(onClick = { exportAction = "copy" }, modifier = Modifier.weight(1f)) {
                                Text("Copy private key")
                            }
                            OutlinedButton(onClick = { exportAction = "share" }, modifier = Modifier.weight(1f)) {
                                Text("Share private key")
                            }
                        }
                    }
                    KeyProtectionLevel.BIOMETRIC -> {
                        Text(
                            text = "Lock this key with biometrics before saving; private keys cannot be copied or exported outside a full encrypted backup.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = { showLockKeyDialog = true },
                            enabled = biometricAvailable && !generating && !lockingKey,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (lockingKey) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.size(8.dp))
                            }
                            Text(if (lockingKey) "Locking…" else "Lock with biometrics")
                        }
                        if (!biometricAvailable) {
                            Text(
                                text = "Set up fingerprint or face unlock in Android settings to lock this key with biometrics.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = {
                                    runCatching { context.startActivity(BiometricAuth.enrollmentIntent()) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Open biometric settings") }
                        }
                    }
                    KeyProtectionLevel.DEVICE_BOUND -> {
                        Text(
                            text = "Device bound keys must be generated on this device. Tap Generate key to replace this key with a non-exportable hardware key.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(
                    text = "No private key set. Paste or import an existing key, or generate a new one below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SecretTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = "Key passphrase (optional)",
            )
            Text("Key protection", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { updateProtectionEnabled(!protectionEnabled) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Enable key protection", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (protectionEnabled) {
                            "Choose how this key is protected"
                        } else {
                            "Standard: no fingerprint prompt; copy and backup allowed"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = protectionEnabled,
                    onCheckedChange = { enabled -> updateProtectionEnabled(enabled) },
                )
            }
            if (protectionEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ProtectionChoiceButton(
                        title = "Biometric protected",
                        subtitle = "Fingerprint unlock · backup allowed",
                        selected = keyProtection == KeyProtectionLevel.BIOMETRIC,
                        onClick = {
                            if (existingDeviceBound) {
                                showDeviceBoundLockedToast()
                            } else {
                                keyProtection = KeyProtectionLevel.BIOMETRIC
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    ProtectionChoiceButton(
                        title = "Device bound",
                        subtitle = "No backup or export",
                        selected = keyProtection == KeyProtectionLevel.DEVICE_BOUND,
                        onClick = {
                            if (existingDeviceBound) {
                                if (keyProtection != KeyProtectionLevel.DEVICE_BOUND) {
                                    showDeviceBoundLockedToast()
                                }
                            } else {
                                keyProtection = KeyProtectionLevel.DEVICE_BOUND
                                if (keyAlgorithm == KeyAlgorithm.ED25519) {
                                    keyAlgorithm = KeyAlgorithm.ECDSA_P256
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
                Text(
                    text = when (keyProtection) {
                        KeyProtectionLevel.STANDARD -> ""
                        KeyProtectionLevel.BIOMETRIC ->
                            if (biometricAvailable) {
                                "Wrapped with a biometric-bound Keystore key. Requires fingerprint/face to use; export is only possible through a full encrypted backup with biometric confirmation."
                            } else {
                                "No strong biometrics are enrolled on this device."
                            }
                        KeyProtectionLevel.DEVICE_BOUND ->
                            "Generated inside Android Keystore secure hardware (StrongBox where available) and signs SSH logins inside secure hardware. Permanently non-exportable and excluded from backups. After generating, add the new public key to the server."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (keyProtection == KeyProtectionLevel.DEVICE_BOUND) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    enabled = !generating && !lockingKey,
                    onClick = { keyFilePicker.launch(arrayOf("*/*")) },
                ) {
                    Text("Import file")
                }
                OutlinedButton(
                    enabled = !generating && !lockingKey,
                    onClick = {
                        pastedKeyText = ""
                        showPasteKeyDialog = true
                    },
                ) {
                    Text("Paste key")
                }
                OutlinedButton(
                    enabled = !generating && !lockingKey,
                    onClick = { showGenerateKeyDialog = true },
                ) {
                    if (generating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.size(8.dp))
                    }
                    Text(if (generating) "Generating…" else "Generate key")
                }
            }
            if (publicKey.isNotBlank()) {
                Text("Public key", style = MaterialTheme.typography.labelLarge)
                AppOutlinedTextField(
                    value = publicKey,
                    onValueChange = {},
                    readOnly = true,
                    minLines = 2,
                    maxLines = 5,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                runCatching {
                                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("Public key", publicKey))
                                }
                            },
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy public key")
                        }
                    },
                )
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showLockKeyDialog) {
        AlertDialog(
            onDismissRequest = { showLockKeyDialog = false },
            title = { Text("Lock private key with biometrics?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "GooseSSH will wrap this identity's existing private key with a biometric-bound key in this device's secure hardware (Android Keystore, using StrongBox where available). The key pair and public key do not change; this converts the stored key to Biometric protected without generating a new key.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "While locked:\n• Using this key requires fingerprint or face unlock.\n• The private key is hidden and cannot be copied or shared.\n• The only export path is a full encrypted backup, which prompts for biometrics and your backup passphrase.\n• The lock cannot be removed later without replacing the key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Keys copied or exported before locking are not affected. If biometrics change or are removed, the locked key may become unrecoverable. For a key that can never be exported, generate a Device bound key instead.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLockKeyDialog = false
                        lockKeyWithBiometrics()
                    },
                ) { Text("Lock key") }
            },
            dismissButton = {
                TextButton(onClick = { showLockKeyDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showGenerateKeyDialog) {
        val algorithms = if (keyProtection == KeyProtectionLevel.DEVICE_BOUND) {
            KeyAlgorithm.entries.filter { it != KeyAlgorithm.ED25519 }
        } else {
            KeyAlgorithm.entries
        }
        AlertDialog(
            onDismissRequest = { showGenerateKeyDialog = false },
            title = { Text(if (existing?.privateKey?.isConfigured == true) "Replace private key" else "Generate private key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Key protection: ${keyProtection.label}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    DropdownSelector(
                        label = "Key type",
                        selectedLabel = keyAlgorithm.label,
                        modifier = Modifier.fillMaxWidth(),
                        options = algorithms.map { algorithm ->
                            algorithm.label to { keyAlgorithm = algorithm }
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showGenerateKeyDialog = false
                        generateKey()
                    },
                    enabled = keyAlgorithm in algorithms,
                ) { Text(if (existing?.privateKey?.isConfigured == true) "Replace" else "Generate") }
            },
            dismissButton = {
                TextButton(onClick = { showGenerateKeyDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showPasteKeyDialog) {
        AlertDialog(
            onDismissRequest = {
                showPasteKeyDialog = false
                pastedKeyText = ""
            },
            title = { Text("Paste private key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Paste an existing PEM or OpenSSH private key. It will be stored according to the selected Key protection when you save.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AppOutlinedTextField(
                        value = pastedKeyText,
                        onValueChange = { pastedKeyText = it },
                        label = { Text("PEM / OpenSSH private key") },
                        minLines = 4,
                        maxLines = 10,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val text = pastedKeyText.trim()
                        if (text.isNotEmpty()) {
                            privateKey = text
                            lockedPrivateKey = null
                            deviceBoundKey = null
                            error = null
                        } else {
                            error = "Pasted key is empty"
                        }
                        showPasteKeyDialog = false
                        pastedKeyText = ""
                    },
                ) { Text("Use key") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showPasteKeyDialog = false
                        pastedKeyText = ""
                    },
                ) { Text("Cancel") }
            },
        )
    }

    val action = exportAction
    if (action != null) {
        AlertDialog(
            onDismissRequest = { exportAction = null },
            title = { Text("Export private key?") },
            text = {
                Text(
                    "This exposes the unencrypted private key outside GooseSSH. Anyone with it can authenticate as this identity. Continue?",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val key = privateKey.trim()
                        exportAction = null
                        if (key.isNotEmpty()) {
                            if (action == "copy") {
                                runCatching {
                                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("Private key", key))
                                }
                                Toast.makeText(context, "Private key copied", Toast.LENGTH_SHORT).show()
                            } else {
                                runCatching {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, key)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share private key"))
                                }.onFailure {
                                    Toast.makeText(context, "No share target available", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                ) {
                    Text(if (action == "copy") "Copy" else "Share")
                }
            },
            dismissButton = {
                TextButton(onClick = { exportAction = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ProtectionChoiceButton(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val border = BorderStroke(
        width = if (selected) 2.dp else 1.dp,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
    )
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = container,
        contentColor = content,
        border = border,
        tonalElevation = if (selected) 0.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                lineHeight = 15.sp,
                color = if (selected) content.copy(alpha = 0.82f) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
