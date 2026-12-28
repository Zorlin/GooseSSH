package com.goosessh.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.data.AppLockManager
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.BiometricAuth
import com.goosessh.app.data.PinAttemptResult
import com.goosessh.app.data.PinLockPolicy
import kotlinx.coroutines.launch

@Composable
fun AppLockScreen(
    repository: AppRepository,
    appLock: AppLockManager,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val settings = state.settings
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val policy = remember { PinLockPolicy() }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val biometricAvailable = remember(activity) { activity?.let(BiometricAuth::isAvailable) == true }
    val showBiometric = settings.lockBiometric && biometricAvailable && activity != null
    BackHandler(enabled = true) { }

    fun attemptPin() {
        when (val result = policy.attempt(pin, settings.appLockPinHash)) {
            PinAttemptResult.Success -> {
                pin = ""
                error = null
                appLock.unlock()
            }
            is PinAttemptResult.Failure -> {
                pin = ""
                error = "Incorrect PIN — ${result.attemptsLeft} attempt(s) left"
            }
            is PinAttemptResult.LockedOut -> {
                pin = ""
                error = "Too many attempts. Try again in ${(result.remainingMs + 999) / 1000}s"
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "GooseSSH locked",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Enter your PIN to continue.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = pin,
                onValueChange = { value -> pin = value.filter { it.isDigit() }.take(8) },
                label = { Text("PIN") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { attemptPin() }),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { attemptPin() },
                enabled = pin.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Unlock")
            }
            if (showBiometric) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        val act = activity ?: return@OutlinedButton
                        scope.launch {
                            BiometricAuth.authenticate(
                                activity = act,
                                title = "Unlock GooseSSH",
                                subtitle = "Confirm biometrics to continue",
                            ).onSuccess {
                                error = null
                                appLock.unlock()
                            }.onFailure {
                                error = it.message ?: "Biometric authentication failed"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Unlock with biometrics")
                }
            }
        }
    }
}
