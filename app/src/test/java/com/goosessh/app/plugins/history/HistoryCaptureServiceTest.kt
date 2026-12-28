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

    @Test
    fun capturesOnlyAfterAuthReconstructsLineAndRedacts() {
        val store = FakeStore()
        val repo = HistoryRepository(store, FakeCodec())
        val policy = CapturePolicy()
        var now = 1000L
        val service = HistoryCaptureService(repo, policy, clock = { now })

        // Before auth the hook is fail-closed.
        service.onInput(session, "echo hidden\r".toByteArray())
        assertTrue(repo.all().isEmpty())

        service.onSessionAuthenticated(session)
        service.onInput(session, "curl -H 'Authorization: Bearer abcdefghijklmnop' http://x".toByteArray())
        service.onInput(session, byteArrayOf(0x7f))
        now = 1200L
        service.onInput(session, "\r".toByteArray())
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

@Test
    fun outputRecognisedSecretPromptsAndEchoDisabledCommandsAreFailClosed() {
        val store = FakeStore()
        val repo = HistoryRepository(store, FakeCodec())
        val policy = CapturePolicy()
        val service = HistoryCaptureService(repo, policy, clock = { 1000L })
        service.onSessionAuthenticated(session)

        // Prompt detection with ANSI colouring pauses before the secret line is typed.
        service.onOutput(session, "\u001b[33m[sudo] password for wings: \u001b[0m".toByteArray())
        assertEquals(setOf(CapturePauseReason.INTERACTIVE_SECRET_PROMPT), policy.status(session).reasons)
        service.onInput(session, "supersecret\r".toByteArray())
        assertTrue(repo.all().isEmpty())
        assertTrue(policy.isRecording(session))

        // Normal command after the prompt is captured again.
        service.onInput(session, "ls -la\r".toByteArray())
        assertEquals(listOf("ls -la"), repo.all().map { it.command })

        // Echo-disabled commands pause capture until echo is restored; the secret line is never stored.
        service.onInput(session, "stty -echo\r".toByteArray())
        assertEquals(setOf(CapturePauseReason.ECHO_DISABLED), policy.status(session).reasons)
        service.onInput(session, "typed-without-echo\r".toByteArray())
        assertFalse(repo.all().any { it.command == "typed-without-echo" })
        service.onInput(session, "stty echo\r".toByteArray())
        assertTrue(policy.isRecording(session))
        service.onInput(session, "pwd\r".toByteArray())
        assertEquals(listOf("ls -la", "stty -echo", "pwd"), repo.all().map { it.command })

        // read -s consumes the next line as secret input without recording it.
        service.onInput(session, "read -s -p 'PIN: ' pin\r".toByteArray())
        service.onInput(session, "1234\r".toByteArray())
        assertFalse(repo.all().any { it.command == "1234" })
        service.onInput(session, "whoami\r".toByteArray())
        assertEquals("whoami", repo.all().last().command)
    }

    @Test
    fun outputSuppressesPromptsWhereSecretWordAppearsInsideTheLastLine() {
        val prompts = listOf(
            "wings@ember's password: ",
            "New password: ",
            "Password for 'https://example.com': ",
            "\u001b[1mEnter PIN:\u001b[0m ",
            "Re-enter passphrase: ",
        )
        for (prompt in prompts) {
            val store = FakeStore()
            val repo = HistoryRepository(store, FakeCodec())
            val policy = CapturePolicy()
            val service = HistoryCaptureService(repo, policy, clock = { 1000L })
            service.onSessionAuthenticated(session)

            service.onOutput(session, prompt.toByteArray())
            assertEquals(
                "Expected prompt to pause capture: $prompt",
                setOf(CapturePauseReason.INTERACTIVE_SECRET_PROMPT),
                policy.status(session).reasons,
            )
            service.onInput(session, "s3cr3t-value\r".toByteArray())
            assertTrue("Secret input was stored for prompt: $prompt", repo.all().isEmpty())

            // Enter clears the prompt and normal capture resumes.
            service.onInput(session, "pwd\r".toByteArray())
            assertEquals(listOf("pwd"), repo.all().map { it.command })
        }
    }

    @Test
    fun outputWithoutSecretWordsDoesNotPauseCapture() {
        val store = FakeStore()
        val repo = HistoryRepository(store, FakeCodec())
        val policy = CapturePolicy()
        val service = HistoryCaptureService(repo, policy, clock = { 1000L })
        service.onSessionAuthenticated(session)

        service.onOutput(session, "Last login: Mon Dec 28 10:00:00\nBuild complete: ok\n".toByteArray())
        assertTrue(policy.isRecording(session))
        service.onInput(session, "whoami\r".toByteArray())
        assertEquals(listOf("whoami"), repo.all().map { it.command })
    }

    @Test
    fun perHostOptOutAndPauseStatesSuppressCaptureAndResetDraft() {
        val store = FakeStore()
        val repo = HistoryRepository(store, FakeCodec())
        val policy = CapturePolicy()
        val service = HistoryCaptureService(repo, policy, clock = { 5000L })
        service.onSessionAuthenticated(session)

        service.setHostOptedOut("host-1", true)
        assertEquals(setOf(CapturePauseReason.HOST_OPT_OUT), policy.status(session).reasons)
        service.onInput(session, "should not record\r".toByteArray())
        assertTrue(repo.all().isEmpty())

        service.setHostOptedOut("host-1", false)
        assertTrue(policy.isRecording(session))
        service.setCaptureEnabled(false)
        assertEquals(setOf(CapturePauseReason.CAPTURE_DISABLED), policy.status(session).reasons)
        service.onInput(session, "also hidden\r".toByteArray())
        assertTrue(repo.all().isEmpty())

        service.setCaptureEnabled(true)
        service.setManualPaused(true)
        assertFalse(policy.isRecording(session))
        service.onInput(session, "paused\r".toByteArray())
        assertTrue(repo.all().isEmpty())

        service.setManualPaused(false)
        service.onInput(session, "recorded\r".toByteArray())
        assertEquals(listOf("recorded"), repo.all().map { it.command })

        // Explicit echo-disabled / secret-prompt safety signals are fail-closed.
        service.setEchoDisabled(session.sessionId, true)
        service.onInput(session, "secret\r".toByteArray())
        assertEquals(1, repo.all().size)
        service.setEchoDisabled(session.sessionId, false)
        service.setInteractiveSecretPrompt(session.sessionId, true)
        service.onInput(session, "secret2\r".toByteArray())
        assertEquals(1, repo.all().size)
        service.setInteractiveSecretPrompt(session.sessionId, false)
        service.onSessionDisconnected(session.sessionId)
        service.onInput(session, "after disconnect\r".toByteArray())
        assertEquals(1, repo.all().size)
    }
}
