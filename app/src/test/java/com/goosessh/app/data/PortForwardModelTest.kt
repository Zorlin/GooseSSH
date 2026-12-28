package com.goosessh.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PortForwardModelTest {
    @Test
    fun summariesDescribeEachForwardMode() {
        assertEquals(
            "localhost:8080 → localhost:80",
            PortForward(mode = PortForwardMode.LOCAL, localPort = 8080, remoteHost = "localhost", remotePort = 80).summary(),
        )
        assertEquals(
            "remote :9000 → localhost:3000",
            PortForward(mode = PortForwardMode.REMOTE, localPort = 9000, remoteHost = "localhost", remotePort = 3000).summary(),
        )
        assertEquals(
            "SOCKS5 on localhost:1080",
            PortForward(mode = PortForwardMode.DYNAMIC, localPort = 1080).summary(),
        )
    }

    @Test
    fun displayNameUsesCustomNameOrDefault() {
        assertEquals("web", PortForward(name = "web").displayName())
        assertEquals("Local :8080", PortForward(localPort = 8080).displayName())
    }
}
