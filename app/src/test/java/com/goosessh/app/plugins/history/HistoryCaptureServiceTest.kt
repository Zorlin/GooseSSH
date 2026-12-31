package com.goosessh.app.plugins.history

import com.goosessh.app.data.Secret
import com.goosessh.app.data.SecretCodec
import com.goosessh.app.plugins.PluginSessionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryCaptureServiceTest {
    private class FakeCodec : SecretCodec {
        override fun encrypt(plain: String): String = "enc:$plain"
        override fun decrypt(value: String): Secret =
            if (value.startsWith("enc:")) Secret.Available(value.removePrefix("enc:")) else Secret.Unreadable(value)
    }

    private class FakeStore : HistoryRawStore {
        val rows = LinkedHashMap<String, HistoryRow>()
        override fun insert(row: HistoryRow): Boolean {
            if (rows.containsKey(row.id)) return false
            rows[row.id] = row
            return true
        }

        override fun update(row: HistoryRow): Boolean {
            if (!rows.containsKey(row.id)) return false
            rows[row.id] = row
            return true
        }

        override fun allRows(): List<HistoryRow> = rows.values.toList()
        override fun clear() = rows.clear()
    }

    private val session = PluginSessionInfo(
        sessionId = "session-a",
        hostConnectionId = "host-1",
        hostNickname = "Production",
        host = "prod.example.com",
        port = 22,
    )

    private class Fixture(clock: () -> Long = { 1000L }) {
        val store = FakeStore()
        val repo = HistoryRepository(store, FakeCodec())
        val policy = CapturePolicy()
        val service = HistoryCaptureService(repo, policy, clock = clock)
    }

    private fun Fixture.type(text: String) {
        service.onInput(session, text.toByteArray())
    }

    private fun Fixture.echo(text: String) {
        service.onOutput(session, text.toByteArray())
    }

    private fun Fixture.submit(command: String, echoed: String? = command) {
        type("$command\r")
        if (echoed != null) echo("$echoed\r\n")
    }

    @Test
    fun capturesOnlyAfterAuthReconstructsEchoedLineAndRedacts() {
        val fixture = Fixture { now }
        val service = fixture.service
        val repo = fixture.repo

        // Before auth the hook is fail-closed.
        fixture.type("echo hidden\r")
        fixture.echo("echo hidden\r\n")
        assertTrue(repo.all().isEmpty())

        service.onSessionAuthenticated(session)
        fixture.type("curl -H 'Authorization: Bearer abcdefghijklmnop' http://x")
        fixture.echo("curl -H 'Authorization: Bearer abcdefghijklmnop' http://x")
        fixture.service.onInput(session, byteArrayOf(0x7f))
        fixture.echo("\b \b")
        now = 1200L
        fixture.type("\r")
        fixture.echo("\r\n")

        val record = repo.all().single()
        assertEquals(
            "curl -H 'Authorization: Bearer [REDACTED]' http://",
            record.command,
        )
        assertTrue(record.redacted)
        assertEquals("host-1", record.hostConnectionId)
        assertEquals("Production", record.hostLabelNickname)
        assertEquals(1000L, record.startedAt)
        assertEquals(1200L, record.endedAt)
        assertEquals(HistoryIds.stableId("session-a", 1), record.id)
        assertEquals(HistorySource.TERMINAL, record.source)
    }

    private var now = 1000L

    @Test
    fun blankedInputIsDiscardedRegardlessOfPromptText() {
        val prompts = listOf(
            "Password: ",
            "wings@ember's password: ",
            "New password: ",
            "Password for 'https://example.com': ",
            "\u001b[1mEnter PIN:\u001b[0m ",
            "Contraseña: ",
            "",
        )
        for (prompt in prompts) {
            val fixture = Fixture()
            fixture.service.onSessionAuthenticated(session)

            // Prompt is displayed, then the remote stops echoing input; no echo of the secret arrives.
            fixture.echo(prompt)
            fixture.type("s3cr3t-value\r")
            fixture.echo("\r\n")
            assertTrue("Secret input was stored for prompt: $prompt", fixture.repo.all().isEmpty())

            // A normally echoed command after the blanked prompt is captured again.
            fixture.submit("pwd")
            assertEquals(listOf("pwd"), fixture.repo.all().map { it.command })
        }
    }

    @Test
    fun echoedCommandsAreCapturedEvenAfterColonPromptText() {
        val fixture = Fixture()
        fixture.service.onSessionAuthenticated(session)

        fixture.echo("Build complete: ok\nwings@ember's password: ")
        fixture.type("whoami")
        fixture.echo("whoami")
        fixture.type("\r")
        fixture.echo("\r\n")

        assertEquals(listOf("whoami"), fixture.repo.all().map { it.command })
    }

    @Test
    fun capturesEchoedCommandsWithAnsiColoringAndPastedMultipleLines() {
        val fixture = Fixture()
        fixture.service.onSessionAuthenticated(session)

        fixture.type("git status\r")
        fixture.echo("\u001b[32mgit status\u001b[0m\r\n")
        fixture.type("echo one\recho two\r")
        fixture.echo("echo one\r\necho two\r\n")

        assertEquals(
            listOf("git status", "echo one", "echo two"),
            fixture.repo.all().map { it.command },
        )
    }

    @Test
    fun capturesRecalledCommandEchoedAfterAShellPromptRedraw() {
        val fixture = Fixture()
        fixture.service.onSessionAuthenticated(session)

        fixture.submit("echo hi")
        fixture.type("\u001b[A")
        fixture.echo("\ruser@host:~$ echo hi")
        fixture.type("\r")
        fixture.echo("\r\n")

        assertEquals(listOf("echo hi", "echo hi"), fixture.repo.all().map { it.command })
    }

    @Test
    fun unverifiedPendingCommandIsDiscardedOnDisconnect() {
        val fixture = Fixture()
        fixture.service.onSessionAuthenticated(session)

        fixture.type("rm -rf /tmp/nope\r")
        // No echo output arrived before disconnect.
        fixture.service.onSessionDisconnected(session.sessionId)
        assertTrue(fixture.repo.all().isEmpty())
    }

    @Test
    fun echoDisabledAndReadSecretCommandsRemainFailClosed() {
        val fixture = Fixture()
        fixture.service.onSessionAuthenticated(session)

        fixture.submit("ls -la")

        // stty -echo disables capture until stty echo, and the secret line is never stored.
        fixture.submit("stty -echo")
        assertEquals(setOf(CapturePauseReason.ECHO_DISABLED), fixture.policy.status(session).reasons)
        fixture.type("typed-without-echo\r")
        assertFalse(fixture.repo.all().any { it.command == "typed-without-echo" })
        fixture.type("stty echo\r")
        assertTrue(fixture.policy.isRecording(session))
        fixture.submit("pwd")
        assertEquals(listOf("ls -la", "stty -echo", "pwd"), fixture.repo.all().map { it.command })

        // read -s consumes the next line as secret input without recording it.
        fixture.submit("read -s -p 'PIN: ' pin")
        fixture.type("1234\r")
        assertFalse(fixture.repo.all().any { it.command == "1234" })
        fixture.submit("whoami")
        assertEquals("whoami", fixture.repo.all().last().command)
    }

    @Test
    fun pendingCommandsAreDiscardedWhenCaptureStops() {
        val stops = listOf<(Fixture) -> Unit>(
            { it.service.setCaptureEnabled(false) },
            { it.service.setManualPaused(true) },
            { it.service.setHostOptedOut("host-1", true) },
        )
        for (stop in stops) {
            val fixture = Fixture()
            fixture.service.onSessionAuthenticated(session)
            fixture.type("echo secret\r")
            stop(fixture)
            fixture.echo("echo secret\r\n")
            assertTrue(fixture.repo.all().isEmpty())
        }
    }

    @Test
    fun perHostOptOutAndPauseStatesSuppressCaptureAndResetDraft() {
        val fixture = Fixture(clock = { 5000L })
        val service = fixture.service
        val policy = fixture.policy
        val repo = fixture.repo
        service.onSessionAuthenticated(session)

        service.setHostOptedOut("host-1", true)
        assertEquals(setOf(CapturePauseReason.HOST_OPT_OUT), policy.status(session).reasons)
        fixture.type("should not record\r")
        fixture.echo("should not record\r\n")
        assertTrue(repo.all().isEmpty())

        service.setHostOptedOut("host-1", false)
        assertTrue(policy.isRecording(session))
        service.setCaptureEnabled(false)
        assertEquals(setOf(CapturePauseReason.CAPTURE_DISABLED), policy.status(session).reasons)
        fixture.type("also hidden\r")
        fixture.echo("also hidden\r\n")
        assertTrue(repo.all().isEmpty())

        service.setCaptureEnabled(true)
        service.setManualPaused(true)
        assertFalse(policy.isRecording(session))
        fixture.type("paused\r")
        fixture.echo("paused\r\n")
        assertTrue(repo.all().isEmpty())

        service.setManualPaused(false)
        fixture.submit("recorded")
        assertEquals(listOf("recorded"), repo.all().map { it.command })

        // Explicit echo-disabled / secret-prompt safety signals are fail-closed.
        service.setEchoDisabled(session.sessionId, true)
        fixture.type("secret\r")
        assertEquals(1, repo.all().size)
        service.setEchoDisabled(session.sessionId, false)
        service.setInteractiveSecretPrompt(session.sessionId, true)
        fixture.type("secret2\r")
        assertEquals(1, repo.all().size)
        service.setInteractiveSecretPrompt(session.sessionId, false)
        service.onSessionDisconnected(session.sessionId)
        fixture.type("after disconnect\r")
        assertTrue(repo.all().size == 1)
    }
}
