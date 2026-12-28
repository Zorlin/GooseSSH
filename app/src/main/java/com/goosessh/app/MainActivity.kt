package com.goosessh.app

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.sessions.SessionService
import com.goosessh.app.shortcuts.LauncherShortcuts
import com.goosessh.app.ui.AppRoot
import com.goosessh.app.ui.screens.AppLockScreen
import com.goosessh.app.ui.theme.GooseTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : FragmentActivity() {
    private val pendingSessionKey = MutableStateFlow<String?>(null)
    private val pendingShortcut = MutableStateFlow<LauncherShortcuts.Target?>(null)

    private fun consumeIntent(intent: Intent?) {
        pendingSessionKey.value = intent?.getStringExtra(SessionService.EXTRA_SESSION_KEY)
        pendingShortcut.value = LauncherShortcuts.parseTarget(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeIntent(intent)
        val app = application as GooseApp
        val repository = app.repository
        val appLock = app.appLock
        appLock.syncEnabled(repository.state.value.settings.appLockEnabled)
        setContent {
            val state by repository.state.collectAsStateWithLifecycle()
            val pendingKey by pendingSessionKey.collectAsStateWithLifecycle()
            val pendingTarget by pendingShortcut.collectAsStateWithLifecycle()
            val locked by appLock.locked.collectAsStateWithLifecycle()
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_STOP -> appLock.onBackground()
                        Lifecycle.Event.ON_START -> appLock.onForeground(repository.state.value.settings)
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            LaunchedEffect(state.settings.hideInRecents) {
                if (state.settings.hideInRecents) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            LaunchedEffect(state.settings.appLockEnabled) {
                appLock.syncEnabled(state.settings.appLockEnabled)
            }
            GooseTheme(themeMode = state.settings.themeMode) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AppRoot(
                        repository = repository,
                        pendingSessionKey = pendingKey,
                        pendingShortcut = pendingTarget,
                        onPendingSessionHandled = { pendingSessionKey.value = null },
                        onPendingShortcutHandled = { pendingShortcut.value = null },
                    )
                    if (locked) {
                        AppLockScreen(repository = repository, appLock = appLock)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            if (VolumeKeyRouter.onVolumeKey?.invoke(event.keyCode) == true) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
