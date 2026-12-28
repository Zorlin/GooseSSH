package com.goosessh.app

import android.app.Application
import com.goosessh.app.data.AppRepository
import com.goosessh.app.sessions.SessionManager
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

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        repository = AppRepository(this)
        sessions = SessionManager(this)
        appScope.launch {
            runCatching { SshKeys.ensureEd25519Support() }
        }
    }
}
