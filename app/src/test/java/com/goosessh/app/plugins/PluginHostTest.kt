package com.goosessh.app.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class PluginHostTest {
    private class MemoryStateStore(initial: Map<String, Boolean> = emptyMap()) : PluginStateStore {
        val values = initial.toMutableMap()
        override fun isEnabled(pluginId: String): Boolean? = values[pluginId]
        override fun setEnabled(pluginId: String, enabled: Boolean) {
            values[pluginId] = enabled
        }
    }

    private class FakeStorage(override val directory: File) : PluginStorage {
        override fun file(name: String): File = File(directory, name)
        override fun databaseFile(name: String): File = File(directory, name)
    }

    private class FakeEnvironment(private val root: File) : PluginEnvironment {
        val storages = mutableMapOf<String, FakeStorage>()
        var hosts: List<PluginHostInfo> = emptyList()
        var sessions: Map<String, PluginSessionInfo> = emptyMap()
        override fun storageFor(pluginId: String): PluginStorage =
            storages.getOrPut(pluginId) { FakeStorage(File(root, pluginId)) }

        override fun hostDirectory(): List<PluginHostInfo> = hosts
        override fun sessionInfo(sessionId: String): PluginSessionInfo? = sessions[sessionId]
    }

    private class TestPlugin(
        id: String,
        capabilities: Set<PluginCapability> = PluginCapability.entries.toSet(),
        val onEnableBlock: (PluginContext) -> Unit = {},
        val onDisableBlock: () -> Unit = {},
    ) : GoosePlugin {
        override val id = id
        override val manifest = PluginManifest(
            id = id,
            displayName = id.substringAfterLast('.'),
            version = "1.0.0",
            description = "test plugin",
            capabilities = capabilities,
        )
        override fun onEnable(context: PluginContext) = onEnableBlock(context)
        override fun onDisable() = onDisableBlock()
    }

    private fun session(id: String = "s1") = PluginSessionInfo(
        sessionId = id,
        hostConnectionId = "host-1",
        hostNickname = "Production",
        host = "prod.example.com",
        port = 22,
    )

    private fun newHost(
        stateStore: PluginStateStore = MemoryStateStore(),
        env: PluginEnvironment = FakeEnvironment(File("build/tmp/plugin-host-test")),
        logs: MutableList<String> = mutableListOf(),
    ): PluginHost = PluginHost(
        environment = env,
        stateStore = stateStore,
        logger = PluginLogger { message, throwable ->
            logs += if (throwable == null) message else "$message: ${throwable.message}"
        },
    )

    @Test
    fun manifestValidationRejectsBadIdsMissingFieldsAndDuplicates() {
        val host = newHost()
        val badId = TestPlugin("NotReverseDNS")
        try {
            host.register(badId)
            fail("Expected invalid id rejection")
        } catch (_: PluginValidationException) {
            // expected
        }

        val blankName = TestPlugin("com.example.blank").let { plugin ->
            object : GoosePlugin {
                override val id = plugin.id
                override val manifest = plugin.manifest.copy(displayName = " ")
                override fun onEnable(context: PluginContext) = Unit
                override fun onDisable() = Unit
            }
        }
        try {
            host.register(blankName)
            fail("Expected blank display name rejection")
        } catch (_: PluginValidationException) {
            // expected
        }

        val mismatched = object : GoosePlugin {
            override val id = "com.example.one"
            override val manifest = TestPlugin("com.example.two").manifest
            override fun onEnable(context: PluginContext) = Unit
            override fun onDisable() = Unit
        }
        try {
            host.register(mismatched)
            fail("Expected id/manifest mismatch")
        } catch (_: PluginValidationException) {
            // expected
        }

        host.register(TestPlugin("com.example.unique"))
        try {
            host.register(TestPlugin("com.example.unique"))
            fail("Expected duplicate rejection")
        } catch (_: PluginValidationException) {
            // expected
        }
    }

    @Test
    fun enableDisablePersistsAndCallsLifecycle() {
        val store = MemoryStateStore()
        val host = newHost(stateStore = store)
        var enabled = 0
        var disabled = 0
        host.register(
            TestPlugin(
                "com.example.persisted",
                onEnableBlock = { enabled++ },
                onDisableBlock = { disabled++ },
            ),
            defaultEnabled = false,
        )
        assertFalse(host.isEnabled("com.example.persisted"))
        assertEquals(0, enabled)

        assertTrue(host.setEnabled("com.example.persisted", true))
        assertTrue(host.isEnabled("com.example.persisted"))
        assertEquals(true, store.values["com.example.persisted"])
        assertEquals(1, enabled)
        assertFalse(host.setEnabled("com.example.persisted", false))
        assertFalse(host.isEnabled("com.example.persisted"))
        assertEquals(false, store.values["com.example.persisted"])
        assertEquals(1, disabled)

        // Persisted state is restored on a fresh host.
        val reloaded = newHost(stateStore = store)
        var restoredEnableCount = 0
        reloaded.register(
            TestPlugin("com.example.persisted", onEnableBlock = { restoredEnableCount++ }),
            defaultEnabled = true,
        )
        assertFalse(reloaded.isEnabled("com.example.persisted"))
        assertEquals(0, restoredEnableCount)
    }

    @Test
    fun hooksAreDispatchedInDeterministicPluginIdOrder() {
        val order = mutableListOf<String>()
        val host = newHost()
        for (id in listOf("com.example.c", "com.example.a", "com.example.b")) {
            host.register(
                TestPlugin(
                    id,
                    onEnableBlock = { ctx ->
                        ctx.observeTerminalInput(object : TerminalInputObserver {
                            override fun onTerminalInput(session: PluginSessionInfo, bytes: ByteArray) {
                                order += id
                            }
                        })
                    },
                ),
            )
        }
        host.dispatchTerminalInput(session(), "ls\r".toByteArray())
        assertEquals(listOf("com.example.a", "com.example.b", "com.example.c"), order)
    }

    @Test
    fun inputObserverReceivesExactBytesAndChunks() {
        val host = newHost()
        val chunks = mutableListOf<String>()
        host.register(
            TestPlugin("com.example.input", onEnableBlock = { ctx ->
                ctx.observeTerminalInput(object : TerminalInputObserver {
                    override fun onTerminalInput(session: PluginSessionInfo, bytes: ByteArray) {
                        chunks += String(bytes, Charsets.UTF_8)
                    }
                })
            }),
        )
        val s = session()
        host.dispatchTerminalInput(s, "ec".toByteArray())
        host.dispatchTerminalInput(s, byteArrayOf(0x1b, '['.code.toByte(), 'D'.code.toByte(), 0x7f.toByte()))
        host.dispatchTerminalInput(s, "ho hi\r".toByteArray())
        assertEquals(
            listOf("ec", "\u001b[D\u007f", "ho hi\r"),
            chunks,
        )
    }

    @Test
    fun exceptionsInEveryHookAreIsolated() {
        val logs = mutableListOf<String>()
        val host = newHost(logs = logs)
        val called = mutableListOf<String>()
        host.register(TestPlugin("com.example.a-broken", onEnableBlock = { ctx ->
            ctx.observeTerminalInput(object : TerminalInputObserver {
                override fun onTerminalInput(session: PluginSessionInfo, bytes: ByteArray) {
                    throw IllegalStateException("input boom")
                }
            })
            ctx.observeTerminalOutput(object : TerminalOutputObserver {
                override fun onTerminalOutput(session: PluginSessionInfo, bytes: ByteArray) {
                    throw IllegalStateException("output boom")
                }
            })
            ctx.claimOsc(7001, object : OscEventInterceptor {
                override fun onOscEvent(session: PluginSessionInfo, event: OscEvent) {
                    throw IllegalStateException("osc boom")
                }
            })
            ctx.addSessionLifecycleListener(object : SessionLifecycleListener {
                override fun onSessionAuthenticated(session: PluginSessionInfo) {
                    throw IllegalStateException("auth boom")
                }
            })
            ctx.addTerminalAction(PluginTerminalAction("a", "Broken") {
                throw IllegalStateException("action boom")
            })
        }))
        host.register(TestPlugin("com.example.b-healthy", onEnableBlock = { ctx ->
            ctx.observeTerminalInput(object : TerminalInputObserver {
                override fun onTerminalInput(session: PluginSessionInfo, bytes: ByteArray) {
                    called += "input"
                }
            })
            ctx.observeTerminalOutput(object : TerminalOutputObserver {
                override fun onTerminalOutput(session: PluginSessionInfo, bytes: ByteArray) {
                    called += "output"
                }
            })
            ctx.addSessionLifecycleListener(object : SessionLifecycleListener {
                override fun onSessionAuthenticated(session: PluginSessionInfo) {
                    called += "auth"
                }
            })
            ctx.addTerminalAction(PluginTerminalAction("b", "Healthy") {
                called += "action"
            })
        }))

        val s = session()
        host.dispatchTerminalInput(s, "hello".toByteArray())
        host.dispatchTerminalOutput(s, "prompt".toByteArray())
        assertTrue(host.interceptOsc(s, 7001, "payload".toByteArray()))
        host.dispatchSessionAuthenticated(s)
        val actions = host.uiState.value.terminalActions
        assertEquals(2, actions.size)
        // Invoking through the host should never throw:
        host.invokeTerminalAction("com.example.a-broken", "a")
        host.invokeTerminalAction("com.example.b-healthy", "b")

        assertEquals(listOf("input", "output", "auth", "action"), called)
        assertTrue(logs.any { it.contains("input boom") })
        assertTrue(logs.any { it.contains("output boom") })
        assertTrue(logs.any { it.contains("osc boom") })
        assertTrue(logs.any { it.contains("auth boom") })
        assertTrue(logs.any { it.contains("action boom") })
    }

    @Test
    fun oscRoutingClaimedUnclaimedMalformedOversizedAndStripped() {
        val host = newHost()
        val received = mutableListOf<Pair<Int, String>>()
        host.register(TestPlugin("com.example.osc", onEnableBlock = { ctx ->
            ctx.claimOsc(7001, object : OscEventInterceptor {
                override fun onOscEvent(session: PluginSessionInfo, event: OscEvent) {
                    received += event.command to String(event.payload, Charsets.UTF_8)
                }
            })
        }))
        val s = session()
        assertFalse(host.interceptOsc(s, 7002, "unclaimed".toByteArray()))
        assertTrue(host.interceptOsc(s, 7001, "hello".toByteArray()))
        assertEquals(listOf(7001 to "hello"), received)

        // Malformed UTF-8 and NUL payloads are rejected (not delivered), but the claimed OSC is still stripped.
        assertTrue(host.interceptOsc(s, 7001, byteArrayOf(0xC3.toByte(), 0x28)))
        assertTrue(host.interceptOsc(s, 7001, byteArrayOf('a'.code.toByte(), 0)))
        // Oversized payload (>64 KiB) is rejected but stripped.
        assertTrue(host.interceptOsc(s, 7001, ByteArray(64 * 1024 + 1) { 'a'.code.toByte() }))
        assertEquals(1, received.size)

        // Exactly at the limit is allowed.
        val atLimit = ByteArray(64 * 1024) { 'b'.code.toByte() }
        assertTrue(host.interceptOsc(s, 7001, atLimit))
        assertEquals(2, received.size)

        // Non-private or reserved OSC numbers cannot be claimed.
        var badClaimRejected = false
        host.register(TestPlugin("com.example.badosc", onEnableBlock = { ctx ->
            try {
                ctx.claimOsc(52, object : OscEventInterceptor {
                    override fun onOscEvent(session: PluginSessionInfo, event: OscEvent) = Unit
                })
            } catch (_: IllegalArgumentException) {
                badClaimRejected = true
            }
        }))
        assertTrue(badClaimRejected)
    }

    @Test
    fun unregisterReleasesOscClaims() {
        val host = newHost()
        host.register(TestPlugin("com.example.osc-owner", onEnableBlock = { ctx ->
            ctx.claimOsc(7001, object : OscEventInterceptor {
                override fun onOscEvent(session: PluginSessionInfo, event: OscEvent) = Unit
            })
        }))
        assertTrue(host.interceptOsc(session(), 7001, "hello".toByteArray()))

        host.unregister("com.example.osc-owner")
        assertFalse(host.interceptOsc(session(), 7001, "hello".toByteArray()))

        val received = mutableListOf<String>()
        host.register(TestPlugin("com.example.osc-new", onEnableBlock = { ctx ->
            ctx.claimOsc(7001, object : OscEventInterceptor {
                override fun onOscEvent(session: PluginSessionInfo, event: OscEvent) {
                    received += String(event.payload, Charsets.UTF_8)
                }
            })
        }))
        assertTrue(host.interceptOsc(session(), 7001, "again".toByteArray()))
        assertEquals(listOf("again"), received)
    }

    @Test
    fun undeclaredCapabilitiesAreDenied() {
        val logs = mutableListOf<String>()
        val host = newHost(logs = logs)
        val errors = mutableListOf<String>()
        host.register(TestPlugin("com.example.nocaps", capabilities = emptySet(), onEnableBlock = { ctx ->
            val checks = listOf<() -> Unit>(
                { ctx.storage },
                { ctx.observeTerminalInput(object : TerminalInputObserver {
                    override fun onTerminalInput(session: PluginSessionInfo, bytes: ByteArray) = Unit
                }) },
                { ctx.observeTerminalOutput(object : TerminalOutputObserver {
                    override fun onTerminalOutput(session: PluginSessionInfo, bytes: ByteArray) = Unit
                }) },
                { ctx.claimOsc(7010, object : OscEventInterceptor {
                    override fun onOscEvent(session: PluginSessionInfo, event: OscEvent) = Unit
                }) },
                { ctx.addSessionLifecycleListener(object : SessionLifecycleListener {}) },
                { ctx.addTerminalAction(PluginTerminalAction("a", "A") {}) },
                { ctx.addSettingsSection(PluginSettingsSection("s", "S") {}) },
                { ctx.addScreen(PluginScreen("scr", "Screen") {}) },
                { ctx.openScreen("scr") },
                { ctx.sessionInfo("s1") },
            )
            for (check in checks) {
                try {
                    check()
                    errors += "allowed"
                } catch (_: PluginCapabilityException) {
                    errors += "denied"
                }
            }
        }))
        assertEquals(10, errors.size)
        assertTrue(errors.all { it == "denied" })
    }

    @Test
    fun uiContributionsRegisterAndUnregisterOnDisable() {
        val host = newHost()
        lateinit var context: PluginContext
        host.register(TestPlugin("com.example.ui", onEnableBlock = { ctx ->
            context = ctx
            ctx.addTerminalAction(PluginTerminalAction("hist", "History") {})
            ctx.addSettingsSection(PluginSettingsSection("settings", "History settings") {})
            ctx.addScreen(PluginScreen("history", "History") {})
            ctx.openScreen("history")
        }))
        val ui = host.uiState.value
        assertEquals(1, ui.terminalActions.size)
        assertEquals(1, ui.settingsSections.size)
        assertEquals(1, ui.screens.size)
        assertEquals("com.example.ui", ui.plugins.single().manifest.id)
        assertEquals(PluginScreenRequest("com.example.ui", "history"), host.screenRequests.value)
        host.consumeScreenRequest()
        assertNull(host.screenRequests.value)

        host.setEnabled("com.example.ui", false)
        val disabledUi = host.uiState.value
        assertTrue(disabledUi.terminalActions.isEmpty())
        assertTrue(disabledUi.settingsSections.isEmpty())
        assertTrue(disabledUi.screens.isEmpty())
        assertFalse(disabledUi.plugins.single().enabled)

        // A disabled context cannot register more UI.
        try {
            context.addTerminalAction(PluginTerminalAction("late", "Late") {})
            fail("Expected disabled plugin rejection")
        } catch (_: PluginCapabilityException) {
            // expected
        }
    }

    @Test
    fun storageIsScopedPerPluginAndSessionMetadataIsAvailable() {
        val env = FakeEnvironment(File("build/tmp/plugin-host-test-scope"))
        val host = newHost(env = env)
        val s = session()
        env.sessions = mapOf(s.sessionId to s)
        env.hosts = listOf(PluginHostInfo("host-1", "Production", "prod.example.com"))
        val dirs = mutableMapOf<String, String>()
        val sessionIds = mutableListOf<String>()
        val hostNames = mutableListOf<String>()
        for (id in listOf("com.example.one", "com.example.two")) {
            host.register(TestPlugin(id, onEnableBlock = { ctx ->
                dirs[id] = ctx.storage.directory.path
                sessionIds += ctx.sessionInfo(s.sessionId)?.sessionId ?: "missing"
                hostNames += ctx.knownHosts().single().displayName
            }))
        }
        assertEquals(2, dirs.size)
        assertTrue(dirs.values.all { it.contains("com.example.") })
        assertTrue(dirs["com.example.one"] != dirs["com.example.two"])
        assertEquals(listOf("s1", "s1"), sessionIds)
        assertEquals(listOf("Production", "Production"), hostNames)
        assertTrue(env.storageFor("com.example.one").directory.path.contains("com.example.one"))
        assertNotNull(env.storageFor("com.example.one").file("settings.json"))
    }

    @Test
    fun lifecycleHooksDoNotFireBeforeAuthAndDisconnectFiresOncePerDispatch() {
        val host = newHost()
        val events = mutableListOf<String>()
        host.register(TestPlugin("com.example.life", onEnableBlock = { ctx ->
            ctx.addSessionLifecycleListener(object : SessionLifecycleListener {
                override fun onSessionConnected(session: PluginSessionInfo) { events += "connected" }
                override fun onSessionAuthenticated(session: PluginSessionInfo) { events += "auth" }
                override fun onSessionDisconnected(session: PluginSessionInfo, reason: String?) {
                    events += "disconnect:$reason"
                }
            })
        }))
        val s = session()
        host.dispatchSessionAuthenticated(s)
        host.dispatchSessionConnected(s)
        host.dispatchSessionDisconnected(s, "closed")
        assertEquals(listOf("auth", "connected", "disconnect:closed"), events)
    }

    @Test
    fun brokenOnEnableIsCaughtAndLeavesPluginDisabled() {
        val logs = mutableListOf<String>()
        val host = newHost(logs = logs)
        host.register(
            TestPlugin("com.example.broken-enable", onEnableBlock = {
                throw IllegalStateException("enable boom")
            }),
            defaultEnabled = true,
        )
        assertFalse(host.isEnabled("com.example.broken-enable"))
        assertTrue(logs.any { it.contains("enable boom") })
        assertTrue(host.uiState.value.terminalActions.isEmpty())
    }
}
