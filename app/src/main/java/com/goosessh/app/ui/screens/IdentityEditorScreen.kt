package com.goosessh.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.GooseApp
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.Identity
import com.goosessh.app.data.KeyAlgorithm
import com.goosessh.app.data.Secret
import com.goosessh.app.data.isBiometricLocked
import com.goosessh.app.data.isUnreadable
import com.goosessh.app.data.mergeEditedSecret
import com.goosessh.app.ui.components.DropdownSelector
import com.goosessh.app.ui.components.GooseTopBar
import com.goosessh.app.ui.components.SecretTextField
import com.goosessh.app.ui.components.SectionTitle
import kotlinx.coroutines.launch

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
    val biometricAvailable = remember { app.biometricCipher.isAvailable(context) }
    var lockedPrivateKey by remember(identityId) {
        mutableStateOf(existing?.privateKey as? Secret.BiometricLocked)
    }
    var keyAlgorithm by remember { mutableStateOf(KeyAlgorithm.ED25519) }
    var lockWithBiometrics by remember { mutableStateOf(false) }
    var exportAction by remember { mutableStateOf<String?>(null) }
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
                    error = null
                } else {
                    error = "Selected file is empty"
                }
            }.onFailure {
                error = "Could not read key file: ${it.message ?: "unknown error"}"
            }
        }
    }

    fun save() {
        val cleanUsername = username.trim()
        if (cleanUsername.isEmpty()) {
            error = "Username is required"
            return
        }
        error = null
        val privateKeySecret = when {
            privateKey.isNotBlank() -> Secret.Available(privateKey.trim())
            lockedPrivateKey != null -> lockedPrivateKey!!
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
        repository.saveIdentity(identity)
        onBack()
    }

    Scaffold(
        topBar = {
            GooseTopBar(
                title = if (existing == null) "New identity" else "Edit identity",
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
            SectionTitle("Identity")
            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = { Text("Nickname (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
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
            OutlinedTextField(
                value = privateKey,
                onValueChange = { value ->
                    privateKey = value
                    if (value.isNotBlank() && lockedPrivateKey != null) {
                        lockedPrivateKey = null
                    }
                },
                label = {
                    Text(
                        if (lockedPrivateKey != null) {
                            "Private key (biometric-protected)"
                        } else {
                            "PEM / OpenSSH private key"
                        },
                    )
                },
                placeholder = if (lockedPrivateKey != null) {
                    { Text("Protected — paste, import or generate to replace") }
                } else {
                    null
                },
                minLines = 4,
                maxLines = 10,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth(),
            )
            if (lockedPrivateKey != null) {
                Text(
                    text = "Protected by biometrics. Unlock when connecting; cannot be copied or exported except inside the full encrypted backup.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else if (privateKey.isNotBlank()) {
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
            SecretTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = "Key passphrase (optional)",
            )
            Text("Generated key type", style = MaterialTheme.typography.labelLarge)
            DropdownSelector(
                label = "Key type",
                selectedLabel = keyAlgorithm.label,
                modifier = Modifier.fillMaxWidth(),
                options = KeyAlgorithm.entries.map { algorithm ->
                    algorithm.label to {
                        keyAlgorithm = algorithm
                        lockWithBiometrics = false
                    }
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = biometricAvailable && !generating) {
                        lockWithBiometrics = !lockWithBiometrics
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Lock generated key with biometrics", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (biometricAvailable) {
                            "Requires biometric unlock when using the key; cannot be exported except in encrypted backup"
                        } else {
                            "No strong biometrics are enrolled on this device"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = lockWithBiometrics && biometricAvailable,
                    enabled = biometricAvailable && !generating,
                    onCheckedChange = { lockWithBiometrics = it },
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    enabled = !generating,
                    onClick = { keyFilePicker.launch(arrayOf("*/*")) },
                ) {
                    Text("Import key file")
                }
                OutlinedButton(
                    enabled = !generating,
                    onClick = {
                        error = null
                        generating = true
                        scope.launch {
                            runCatching { repository.generateKeyPair(keyAlgorithm) }
                                .onSuccess { (privatePem, publicLine) ->
                                    if (lockWithBiometrics) {
                                        if (!biometricAvailable) {
                                            error = "No strong biometrics are enrolled on this device"
                                        } else if (activity == null) {
                                            error = "Biometric unlock is unavailable in this context"
                                        } else {
                                            val encrypted = app.biometricCipher.encrypt(activity, privatePem)
                                            encrypted.onSuccess { ciphertext ->
                                                privateKey = ""
                                                lockedPrivateKey = Secret.BiometricLocked(ciphertext)
                                                publicKey = publicLine
                                                passphrase = ""
                                                error = null
                                            }.onFailure {
                                                error = "Biometric protection failed: ${it.message ?: "unknown error"}"
                                            }
                                        }
                                    } else {
                                        privateKey = privatePem
                                        lockedPrivateKey = null
                                        publicKey = publicLine
                                        passphrase = ""
                                    }
                                }
                                .onFailure {
                                    error = "Key generation failed: ${it.message ?: "unknown error"}"
                                }
                            generating = false
                        }
                    },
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
                OutlinedTextField(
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
