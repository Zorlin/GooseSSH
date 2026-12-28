package com.goosessh.app.shortcuts

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.goosessh.app.MainActivity
import com.goosessh.app.R
import com.goosessh.app.data.AppState
import com.goosessh.app.data.ConnectionProfile
import com.goosessh.app.data.PortForward
import java.util.concurrent.ConcurrentHashMap

/**
 * Creates launcher home-screen shortcuts for saved connections and port forwards,
 * parses the intents those shortcuts launch, and keeps pinned tiles in sync with
 * later connection/port-forward edits.
 */
object LauncherShortcuts {
    const val ACTION_OPEN_CONNECTION = "com.goosessh.app.action.OPEN_CONNECTION"
    const val EXTRA_CONNECTION_ID = "com.goosessh.app.extra.CONNECTION_ID"
    const val ACTION_OPEN_PORT_FORWARD = "com.goosessh.app.action.OPEN_PORT_FORWARD"
    const val EXTRA_PORT_FORWARD_ID = "com.goosessh.app.extra.PORT_FORWARD_ID"

    private const val CONNECTION_PREFIX = "conn-"
    private const val PORT_FORWARD_PREFIX = "pf-"
    private val publishedSignatures = ConcurrentHashMap<String, String>()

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

    fun connectionShortcutId(connectionId: String): String = "$CONNECTION_PREFIX$connectionId"

    fun portForwardShortcutId(portForwardId: String): String = "$PORT_FORWARD_PREFIX$portForwardId"

    internal fun connectionShortcutLabel(connection: ConnectionProfile): String =
        connection.displayName().ifBlank { "Connection" }

    internal fun connectionShortcutLongLabel(connection: ConnectionProfile): String {
        val label = connectionShortcutLabel(connection)
        val endpoint = if (connection.host.isNotBlank()) connection.endpoint() else ""
        return if (endpoint.isBlank()) "Connect to $label" else "Connect to $label ($endpoint)"
    }

    internal fun connectionShortcutSignature(connection: ConnectionProfile): String = listOf(
        connectionShortcutLabel(connection),
        connectionShortcutLongLabel(connection),
        connection.iconKind,
        connection.iconValue.length.toString(),
        connection.iconValue.hashCode().toString(),
        connection.iconColorArgb?.toString().orEmpty(),
    ).joinToString("|")

    internal fun portForwardShortcutLabel(forward: PortForward): String =
        forward.displayName().ifBlank { "Port forward" }

    internal fun portForwardShortcutSignature(forward: PortForward): String = listOf(
        portForwardShortcutLabel(forward),
        forward.mode.name,
        forward.localPort.toString(),
        forward.remoteHost,
        forward.remotePort.toString(),
    ).joinToString("|")

    fun pinConnection(context: Context, connection: ConnectionProfile): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        return runCatching {
            ShortcutManagerCompat.requestPinShortcut(context, buildConnectionShortcut(context, connection), null)
        }.getOrDefault(false)
    }

    fun pinPortForward(context: Context, forward: PortForward): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        return runCatching {
            ShortcutManagerCompat.requestPinShortcut(context, buildPortForwardShortcut(context, forward), null)
        }.getOrDefault(false)
    }

    /**
     * Refreshes the label/icon of pinned shortcuts whose backing connection or port
     * forward has changed since the last update, and forgets signatures for tiles
     * the user has unpinned.
     */
    @Synchronized
    fun syncPinnedShortcuts(context: Context, state: AppState) {
        val pinnedIds = runCatching {
            ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
                .mapNotNull { it.id }
                .toSet()
        }.getOrNull() ?: return
        publishedSignatures.keys.retainAll(pinnedIds)
        if (pinnedIds.isEmpty()) return

        val pendingUpdates = mutableListOf<Triple<String, String, ShortcutInfoCompat>>()

        state.connections.forEach { connection ->
            val id = connectionShortcutId(connection.id)
            if (id !in pinnedIds) return@forEach
            val signature = connectionShortcutSignature(connection)
            if (publishedSignatures[id] != signature) {
                pendingUpdates += Triple(id, signature, buildConnectionShortcut(context, connection))
            }
        }
        state.portForwards.forEach { forward ->
            val id = portForwardShortcutId(forward.id)
            if (id !in pinnedIds) return@forEach
            val signature = portForwardShortcutSignature(forward)
            if (publishedSignatures[id] != signature) {
                pendingUpdates += Triple(id, signature, buildPortForwardShortcut(context, forward))
            }
        }
        if (pendingUpdates.isEmpty()) return
        val maxBatch = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceAtLeast(1)
        pendingUpdates.chunked(maxBatch).forEach { batch ->
            val updated = runCatching {
                ShortcutManagerCompat.updateShortcuts(context, batch.map { it.third })
            }.getOrDefault(false)
            if (updated) {
                batch.forEach { (id, signature, _) -> publishedSignatures[id] = signature }
            }
        }
    }

    private fun buildConnectionShortcut(context: Context, connection: ConnectionProfile): ShortcutInfoCompat {
        val id = connectionShortcutId(connection.id)
        val label = connectionShortcutLabel(connection)
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_CONNECTION
            putExtra(EXTRA_CONNECTION_ID, connection.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(label.take(40))
            .setLongLabel(connectionShortcutLongLabel(connection).take(80))
            .setIcon(ShortcutIcons.forConnection(context, connection))
            .setIntent(intent)
            .build()
    }

    private fun buildPortForwardShortcut(context: Context, forward: PortForward): ShortcutInfoCompat {
        val id = portForwardShortcutId(forward.id)
        val label = portForwardShortcutLabel(forward)
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_PORT_FORWARD
            putExtra(EXTRA_PORT_FORWARD_ID, forward.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(label.take(40))
            .setLongLabel("Start port forward $label".take(80))
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut))
            .setIntent(intent)
            .build()
    }
}
