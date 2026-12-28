package com.goosessh.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.goosessh.app.data.BiometricUnlockDuration

@Composable
fun BiometricUnlockDialog(
    identityName: String,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onUnlock: (BiometricUnlockDuration) -> Unit,
) {
    var duration by remember { mutableStateOf(BiometricUnlockDuration.FIFTEEN_MINUTES) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Unlock private key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "The private key for $identityName is protected by biometrics. Authenticate to use it for this session.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                DropdownSelector(
                    label = "Keep key unlocked",
                    selectedLabel = duration.label,
                    modifier = Modifier.fillMaxWidth(),
                    options = BiometricUnlockDuration.entries.map { option ->
                        option.label to { duration = option }
                    },
                )
                error?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onUnlock(duration) },
                enabled = !busy,
            ) {
                Text(if (busy) "Waiting…" else "Unlock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
    )
}
