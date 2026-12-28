package com.goosessh.app

import android.app.Application
import com.goosessh.app.data.AppLockManager
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.BiometricKeyCipher
import com.goosessh.app.data.BiometricUnlockCache
import android.util.Log
import com.goosessh.app.data.DeviceBoundKeyManager
import com.goosessh.app.plugins.AndroidPluginEnvironment
import com.goosessh.app.plugins.BuiltInPlugins
import com.goosessh.app.plugins.PluginHost
import com.goosessh.app.plugins.PluginHostInfo
import com.goosessh.app.plugins.PluginLogger
import com.goosessh.app.plugins.PluginSessionInfo
import com.goosessh.app.plugins.RepositoryPluginStateStore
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

    lateinit var plugins: PluginHost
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
        plugins = PluginHost(
            environment = AndroidPluginEnvironment(
                context = this,
                hostDirectoryProvider = {
                    repository.state.value.connections.map { connection ->
                        PluginHostInfo(connection.id, connection.displayName(), connection.host)
                    }
                },
                sessionInfoProvider = { sessionId ->
                    sessions.sessions.value.values.firstOrNull { session ->
                        session.spec.sessionKey == sessionId || session.spec.connectionId == sessionId
                    }?.let { session ->
                        PluginSessionInfo(
                            sessionId = session.spec.sessionKey,
                            hostConnectionId = session.spec.connectionId,
                            hostNickname = session.spec.nickname.ifBlank { session.spec.host },
                            host = session.spec.host,
                            port = session.spec.port,
                        )
                    }
                },
                inputSender = { sessionId, bytes -> sessions.injectInput(sessionId, bytes) },
            ),
            stateStore = RepositoryPluginStateStore(repository),
            logger = PluginLogger { message, throwable ->
                if (throwable != null) Log.e("PluginHost", message, throwable) else Log.w("PluginHost", message)
            },
        )
        BuiltInPlugins.register(plugins)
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
