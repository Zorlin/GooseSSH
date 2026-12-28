package com.goosessh.app

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.sessions.SessionService
import com.goosessh.app.shortcuts.LauncherShortcuts
import com.goosessh.app.ui.AppRoot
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
        val repository = (application as GooseApp).repository
        setContent {
            val state by repository.state.collectAsStateWithLifecycle()
            val pendingKey by pendingSessionKey.collectAsStateWithLifecycle()
            val pendingTarget by pendingShortcut.collectAsStateWithLifecycle()
            GooseTheme(themeMode = state.settings.themeMode) {
                AppRoot(
                    repository = repository,
                    pendingSessionKey = pendingKey,
                    pendingShortcut = pendingTarget,
                    onPendingSessionHandled = { pendingSessionKey.value = null },
                    onPendingShortcutHandled = { pendingShortcut.value = null },
                )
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
