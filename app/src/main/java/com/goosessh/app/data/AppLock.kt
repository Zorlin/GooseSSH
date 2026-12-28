package com.goosessh.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppLockManager(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private var initialized = false
    private var enabled = false
    private var backgroundedAtMs: Long? = null

    fun syncEnabled(enabled: Boolean) {
        if (!initialized) {
            initialized = true
            this.enabled = enabled
            if (enabled) _locked.value = true
            return
        }
        this.enabled = enabled
        if (!enabled) {
            _locked.value = false
            backgroundedAtMs = null
        }
    }

    fun onBackground() {
        backgroundedAtMs = clock()
    }

    fun onForeground(settings: AppSettings) {
        syncEnabled(settings.appLockEnabled)
        if (!settings.appLockEnabled) {
            _locked.value = false
            backgroundedAtMs = null
            return
        }
        val since = backgroundedAtMs ?: return
        val timeoutMs = settings.lockAfterMinutes.coerceAtLeast(0) * 60_000L
        if (clock() - since >= timeoutMs) {
            _locked.value = true
        }
        backgroundedAtMs = null
    }

    fun lockNow() {
        if (enabled) _locked.value = true
    }

    fun unlock() {
        _locked.value = false
        backgroundedAtMs = null
    }
}
