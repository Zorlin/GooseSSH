package com.goosessh.app.shortcuts

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.goosessh.app.MainActivity
import com.goosessh.app.R
import com.goosessh.app.data.ConnectionProfile
import com.goosessh.app.data.PortForward

/**
 * Creates launcher home-screen shortcuts for saved connections and port forwards,
 * and parses the intents those shortcuts launch.
 */
object LauncherShortcuts {
    const val ACTION_OPEN_CONNECTION = "com.goosessh.app.action.OPEN_CONNECTION"
    const val EXTRA_CONNECTION_ID = "com.goosessh.app.extra.CONNECTION_ID"
    const val ACTION_OPEN_PORT_FORWARD = "com.goosessh.app.action.OPEN_PORT_FORWARD"
    const val EXTRA_PORT_FORWARD_ID = "com.goosessh.app.extra.PORT_FORWARD_ID"

    sealed interface Target {
        val id: String

        data class Connection(override val id: String) : Target
        data class PortForward(override val id: String) : Target
    }

    fun parseTarget(intent: Intent?): Target? {
        if (intent == null) return null
        return when (intent.action) {
            ACTION_OPEN_CONNECTION -> intent.getStringExtra(EXTRA_CONNECTION_ID)
                ?.takeIf { it.isNotBlank() }
                ?.let(Target::Connection)

            ACTION_OPEN_PORT_FORWARD -> intent.getStringExtra(EXTRA_PORT_FORWARD_ID)
                ?.takeIf { it.isNotBlank() }
                ?.let(Target::PortForward)

            else -> null
        }
    }

    fun pinConnection(context: Context, connection: ConnectionProfile): Boolean {
        val label = connection.displayName().ifBlank { "Connection" }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_CONNECTION
            putExtra(EXTRA_CONNECTION_ID, connection.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return requestPin(
            context = context,
            id = "conn-${connection.id}",
            shortLabel = label,
            longLabel = "Connect to $label",
            intent = intent,
        )
    }

    fun pinPortForward(context: Context, forward: PortForward): Boolean {
        val label = forward.displayName().ifBlank { "Port forward" }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_PORT_FORWARD
            putExtra(EXTRA_PORT_FORWARD_ID, forward.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return requestPin(
            context = context,
            id = "pf-${forward.id}",
            shortLabel = label,
            longLabel = "Start port forward $label",
            intent = intent,
        )
    }

    private fun requestPin(
        context: Context,
        id: String,
        shortLabel: String,
        longLabel: String,
        intent: Intent,
    ): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val info = ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(shortLabel.take(40))
            .setLongLabel(longLabel.take(80))
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut))
            .setIntent(intent)
            .build()
        return runCatching {
            ShortcutManagerCompat.requestPinShortcut(context, info, null)
        }.getOrDefault(false)
    }
}
