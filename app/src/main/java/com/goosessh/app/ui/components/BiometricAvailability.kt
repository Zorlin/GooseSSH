package com.goosessh.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.goosessh.app.data.BiometricAuth

/**
 * Tracks whether strong biometrics are currently enrolled, refreshing when the
 * screen resumes (for example after returning from Android biometric settings).
 */
@Composable
fun rememberBiometricAvailable(activity: FragmentActivity?): Boolean {
    var available by remember(activity) {
        mutableStateOf(activity?.let(BiometricAuth::isAvailable) == true)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                available = activity?.let(BiometricAuth::isAvailable) == true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return available
}
