package com.goosessh.app.sessions

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.goosessh.app.GooseApp
import com.goosessh.app.MainActivity
import com.goosessh.app.R
import com.goosessh.app.ssh.SessionStatus

class SessionService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Active SSH sessions",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps background SSH sessions running"
            setShowBadge(false)
        }
        manager?.createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sessionManager = (application as GooseApp).sessions
        if (intent?.action == ACTION_DISCONNECT) {
            val key = intent.getStringExtra(EXTRA_KEY)
            if (key != null) {
                sessionManager.close(key)
            } else {
                sessionManager.closeAll()
            }
            if (sessionManager.backgrounded.value.isEmpty()) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        val backgrounded = sessionManager.snapshotBackgrounded()
        if (backgrounded.isEmpty()) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val notification = buildNotification(sessionManager, backgrounded)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(
        manager: SessionManager,
        backgrounded: List<Pair<String, com.goosessh.app.ssh.TerminalSession>>,
    ): Notification {
        val firstKey = backgrounded.first().first
        val first = backgrounded.first().second
        val status = first.status.value
        val statusText = when (status) {
            SessionStatus.Connecting -> "Connecting…"
            SessionStatus.Authenticating -> "Authenticating…"
            is SessionStatus.Connected -> "Connected · ${status.host}:${status.port}"
            is SessionStatus.Exited -> "Session ended"
            is SessionStatus.Disconnected -> status.reason?.let { "Disconnected · $it" } ?: "Disconnected"
            is SessionStatus.Failed -> "Connection failed"
        }
        val title = if (backgrounded.size == 1) {
            "GooseSSH — ${first.spec.displayName()}"
        } else {
            "GooseSSH — ${backgrounded.size} active sessions"
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SESSION_KEY, firstKey)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val disconnectIntent = Intent(this, SessionService::class.java).apply {
            action = ACTION_DISCONNECT
            if (backgrounded.size == 1) putExtra(EXTRA_KEY, firstKey)
        }
        val disconnectPending = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(statusText)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                if (backgrounded.size == 1) "Disconnect" else "Close all",
                disconnectPending,
            )
            .build()
    }

    companion object {
        const val CHANNEL_ID = "goosessh_active_sessions"
        const val NOTIFICATION_ID = 1001
        const val ACTION_DISCONNECT = "com.goosessh.app.action.DISCONNECT_SESSION"
        const val EXTRA_KEY = "session_key"
        const val EXTRA_SESSION_KEY = "com.goosessh.app.extra.SESSION_KEY"
    }
}
