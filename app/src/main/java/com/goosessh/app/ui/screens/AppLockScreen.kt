package com.goosessh.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.goosessh.app.data.AppLockManager
import com.goosessh.app.data.BiometricAuth
import com.goosessh.app.data.BiometricPromptResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun AppLockScreen(
    appLock: AppLockManager,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var biometricAvailable by remember(activity) {
        mutableStateOf(activity?.let(BiometricAuth::isAvailable) == true)
    }
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var authenticating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = true) { }

    DisposableEffect(lifecycleOwner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    biometricAvailable = activity?.let(BiometricAuth::isAvailable) == true
                    resumed = true
                }
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    suspend fun authenticate() {
        val act = activity ?: return
        if (authenticating || !biometricAvailable) return
        authenticating = true
        error = null
        try {
            when (
                val result = BiometricAuth.authenticate(
                    activity = act,
                    title = "Unlock GooseSSH",
                    subtitle = "Confirm biometrics to continue",
                )
            ) {
                BiometricPromptResult.Success -> appLock.unlock()
                BiometricPromptResult.Cancelled ->
                    error = "Authentication cancelled — tap below to try again."
                is BiometricPromptResult.Failed -> error = result.message
            }
        } finally {
            authenticating = false
        }
    }

    // Only key on biometricAvailability so a lifecycle pause during the system
    // prompt does not cancel the in-flight authentication.
    LaunchedEffect(biometricAvailable) {
        if (!biometricAvailable) return@LaunchedEffect
        snapshotFlow { resumed }.first { it }
        authenticate()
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
                text = if (biometricAvailable) {
                    "Use your fingerprint or face to continue."
                } else {
                    "Biometric unlock is unavailable. Set up a fingerprint or face in Android settings, then return here."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(20.dp))
            if (biometricAvailable) {
                Button(
                    onClick = { scope.launch { authenticate() } },
                    enabled = !authenticating && activity != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (authenticating) "Waiting for biometrics…" else "Unlock with biometrics")
                }
            } else {
                Button(
                    onClick = {
                        runCatching { context.startActivity(BiometricAuth.enrollmentIntent()) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Open biometric settings")
                }
            }
        }
    }
}
