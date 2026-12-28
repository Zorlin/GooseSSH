package com.goosessh.app

import android.app.Application
import com.goosessh.app.data.AppLockManager
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.BiometricKeyCipher
import com.goosessh.app.data.BiometricUnlockCache
import com.goosessh.app.data.DeviceBoundKeyManager
import com.goosessh.app.sessions.SessionManager
import com.goosessh.app.shortcuts.LauncherShortcuts
import androidx.glance.appwidget.updateAll
import com.goosessh.app.widget.GooseConnectionsWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.connectbot.sshlib.SshKeys

class GooseApp : Application() {
    lateinit var repository: AppRepository
        private set

    lateinit var sessions: SessionManager
        private set

    lateinit var biometricCipher: BiometricKeyCipher
        private set

    lateinit var biometricUnlockCache: BiometricUnlockCache
        private set

    lateinit var appLock: AppLockManager
        private set

    lateinit var deviceBoundKeys: DeviceBoundKeyManager
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        repository = AppRepository(this)
        sessions = SessionManager(this)
        biometricCipher = BiometricKeyCipher()
        biometricUnlockCache = BiometricUnlockCache()
        appLock = AppLockManager()
        deviceBoundKeys = DeviceBoundKeyManager(this)
        appScope.launch {
            runCatching { SshKeys.ensureEd25519Support() }
        }
        appScope.launch {
            repository.state.collect { state ->
                runCatching { GooseConnectionsWidget().updateAll(this@GooseApp) }
                runCatching { LauncherShortcuts.syncPinnedShortcuts(this@GooseApp, state) }
            }
        }
    }
}
