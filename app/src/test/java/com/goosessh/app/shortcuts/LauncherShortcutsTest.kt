package com.goosessh.app.shortcuts

import com.goosessh.app.data.ConnectionProfile
import com.goosessh.app.data.PortForward
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LauncherShortcutsTest {
    @Test
    fun connectionShortcutLabelsFollowDisplayNameAndEndpoint() {
        val base = ConnectionProfile(
            id = "prod",
            nickname = "Production",
            host = "prod.example.com",
            port = 22,
        )
        assertEquals("Production", LauncherShortcuts.connectionShortcutLabel(base))
        assertEquals(
            "Connect to Production (prod.example.com)",
            LauncherShortcuts.connectionShortcutLongLabel(base),
        )
        assertEquals(
            "prod.example.com",
            LauncherShortcuts.connectionShortcutLabel(base.copy(nickname = "")),
        )
    }

    @Test
    fun connectionSignatureChangesWhenDetailsOrIconChange() {
        val base = ConnectionProfile(
            id = "prod",
            nickname = "Production",
            host = "prod.example.com",
            port = 22,
            iconKind = "builtin",
            iconValue = "server",
            iconColorArgb = 0xFF539BF5,
        )
        val signature = LauncherShortcuts.connectionShortcutSignature(base)

        assertNotEquals(signature, LauncherShortcuts.connectionShortcutSignature(base.copy(nickname = "Prod")))
        assertNotEquals(signature, LauncherShortcuts.connectionShortcutSignature(base.copy(host = "prod2.example.com")))
        assertNotEquals(signature, LauncherShortcuts.connectionShortcutSignature(base.copy(port = 2222)))
        assertNotEquals(signature, LauncherShortcuts.connectionShortcutSignature(base.copy(iconKind = "emoji", iconValue = "🚀")))
        assertNotEquals(signature, LauncherShortcuts.connectionShortcutSignature(base.copy(iconValue = "router")))
        assertNotEquals(signature, LauncherShortcuts.connectionShortcutSignature(base.copy(iconColorArgb = 0xFF57AB5A)))

        assertEquals(
            signature,
            LauncherShortcuts.connectionShortcutSignature(base.copy(lastConnectedAt = 1234L, connectionCount = 9)),
        )
    }

    @Test
    fun portForwardSignatureTracksLabelAndEndpointDetails() {
        val forward = PortForward(id = "pf", name = "web", localPort = 8080)
        val signature = LauncherShortcuts.portForwardShortcutSignature(forward)
        assertEquals("web", LauncherShortcuts.portForwardShortcutLabel(forward))
        assertNotEquals(signature, LauncherShortcuts.portForwardShortcutSignature(forward.copy(name = "api")))
        assertNotEquals(signature, LauncherShortcuts.portForwardShortcutSignature(forward.copy(localPort = 8081)))
        assertNotEquals(signature, LauncherShortcuts.portForwardShortcutSignature(forward.copy(remotePort = 443)))
        assertEquals(signature, LauncherShortcuts.portForwardShortcutSignature(forward.copy(enabled = true)))
    }
}
