package com.goosessh.app.plugins.history

import com.goosessh.app.data.Secret
import com.goosessh.app.data.SecretCodec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryRepositoryTest {
    private class FakeCodec : SecretCodec {
        override fun encrypt(plain: String): String = "enc:$plain"
        override fun decrypt(value: String): Secret =
            if (value.startsWith("enc:")) Secret.Available(value.removePrefix("enc:")) else Secret.Unreadable(value)
    }

    private class FakeRawStore : HistoryRawStore {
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

    private fun record(
        id: String = "id-1",
        sessionId: String = "session-1",
        hostId: String? = "host-1",
        hostLabel: String = "Production",
        command: String = "ls -la",
        startedAt: Long = 1000L,
        endedAt: Long = 1100L,
    ) = HistoryRecord(
        id = id,
        sessionId = sessionId,
        hostConnectionId = hostId,
        hostLabelNickname = hostLabel,
        command = command,
        startedAt = startedAt,
        endedAt = endedAt,
        source = HistorySource.TERMINAL,
    )

    @Test
    fun stableIdsAreDeterministicPerSessionAndSequence() {
        val first = HistoryIds.stableId("session-1", 1)
        val second = HistoryIds.stableId("session-1", 2)
        assertEquals(first, HistoryIds.stableId("session-1", 1))
        assertFalse(first == second)
        assertTrue(first.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun storesCommandEncryptedAndReadsBackIdempotently() {
        val raw = FakeRawStore()
        val repo = HistoryRepository(raw, FakeCodec())
        assertTrue(repo.add(record(command = "echo secret")))
        assertFalse(repo.add(record(command = "echo secret")))
        val row = raw.rows.values.single()
        assertEquals("enc:echo secret", row.commandCipher)
        assertFalse(row.commandCipher.contains("echo secret") && row.commandCipher == "echo secret")
        val loaded = repo.all().single()
        assertEquals("echo secret", loaded.command)
        assertEquals("Production", loaded.hostLabelNickname)
        assertEquals("host-1", loaded.hostConnectionId)
        assertNull(loaded.cwd)
        assertNull(loaded.exitCode)
    }

    @Test
    fun exportImportRoundTripIsIdempotentAndVersioned() {
        val raw1 = FakeRawStore()
        val repo1 = HistoryRepository(raw1, FakeCodec())
        repo1.add(record(id = "a", command = "pwd", startedAt = 100, endedAt = 110))
        repo1.add(record(id = "b", command = "echo hi", startedAt = 200, endedAt = 220))
        repo1.add(record(id = "c", command = "false", hostId = "host-2", hostLabel = "Lab", startedAt = 300, endedAt = 330))
        val exported = repo1.exportJson()

        val envelope = JSONObject(exported)
        assertEquals("goosessh-history", envelope.getString("format"))
        assertEquals(1, envelope.getInt("version"))
        assertEquals(3, envelope.getJSONArray("records").length())

        val raw2 = FakeRawStore()
        val repo2 = HistoryRepository(raw2, FakeCodec())
        val firstImport = repo2.importJson(exported)
        assertEquals(HistoryImportResult(imported = 3, skipped = 0), firstImport)
        val secondImport = repo2.importJson(exported)
        assertEquals(HistoryImportResult(imported = 0, skipped = 3), secondImport)
        assertEquals(3, repo2.all().size)
    }

    @Test
    fun importsV1FixtureWithMissingNullableFieldsAndMigratesSchema() {
        val fixture = """
            {
              "format": "goosessh-history",
              "version": 1,
              "records": [
                {
                  "id": "v1-record",
                  "session_id": "old-session",
                  "host_connection_id": "old-host",
                  "host_label_nickname": "Old box",
                  "command": "uptime",
                  "started_at": 10,
                  "ended_at": 20,
                  "source": "terminal",
                  "redacted": false
                }
              ]
            }
        """.trimIndent()
        val repo = HistoryRepository(FakeRawStore(), FakeCodec())
        val result = repo.importJson(fixture)
        assertEquals(1, result.imported)
        val record = repo.all().single()
        assertEquals("uptime", record.command)
        assertNull(record.cwd)
        assertNull(record.exitCode)

        val statements = mutableListOf<String>()
        assertEquals(2, HistorySchema.migrate({ statements += it }, fromVersion = 1))
        assertEquals(
            listOf(
                "ALTER TABLE history ADD COLUMN cwd TEXT",
                "ALTER TABLE history ADD COLUMN exit_code INTEGER",
            ),
            statements,
        )
        assertEquals(2, HistorySchema.CURRENT_VERSION)
        assertEquals(0, HistorySchema.migrate({ statements += it }, fromVersion = 2))

        val freshStatements = mutableListOf<String>()
        assertEquals(1, HistorySchema.migrate({ freshStatements += it }, fromVersion = 0))
        assertEquals(listOf(HistorySchema.CREATE_V2), freshStatements)
    }

    @Test
    fun exportSanitizePassRedactsSecretsAndReportsPreview() {
        val raw = FakeRawStore()
        val repo = HistoryRepository(raw, FakeCodec())
        repo.add(record(id = "a", command = "echo ghp_abcdefghijklmnopqrstuvwxyz0123456789"))
        repo.add(record(id = "b", command = "ls -la"))
        val preview = repo.sanitizePreview()
        assertEquals(2, preview.records.size)
        assertTrue(preview.records[0].command.contains("[REDACTED]"))
        assertFalse(preview.records[0].command.contains("ghp_"))
        assertEquals(1, preview.changedCount)

        val exported = repo.exportJson(sanitize = true)
        assertFalse(exported.contains("ghp_abcdefghijklmnopqrstuvwxyz0123456789"))
        assertTrue(exported.contains("[REDACTED]"))
    }

    @Test
    fun sanitizeStoredRewritesExistingSecretRowsAndReportsOnlyChangedRows() {
        val raw = FakeRawStore()
        val repo = HistoryRepository(raw, FakeCodec())
        repo.add(record(id = "a", command = "mysql -p12345678 -u root"))
        repo.add(record(id = "b", command = "mkdir -p /srv/goose"))
        repo.add(record(id = "c", command = "curl -u user:pass https://example.com"))

        val changed = repo.sanitizeStored()
        assertEquals(2, changed)
        assertEquals("enc:mysql -p[REDACTED] -u root", raw.rows.getValue("a").commandCipher)
        assertTrue(raw.rows.getValue("a").redacted)
        assertEquals("enc:mkdir -p /srv/goose", raw.rows.getValue("b").commandCipher)
        assertFalse(raw.rows.getValue("b").redacted)
        assertEquals("enc:curl -u user:[REDACTED] https://example.com", raw.rows.getValue("c").commandCipher)
        assertTrue(raw.rows.getValue("c").redacted)
        assertEquals(0, repo.sanitizeStored())
        assertEquals(
            listOf("mysql -p[REDACTED] -u root", "mkdir -p /srv/goose", "curl -u user:[REDACTED] https://example.com"),
            repo.all().map { it.command },
        )
    }

    @Test
    fun searchAndFilterLogicCoversFuzzySubstringHostAndFailures() {
        val records = listOf(
            record(id = "1", command = "git status", hostId = "host-1", hostLabel = "Production", startedAt = 100, endedAt = 100),
            record(id = "2", command = "docker compose up -d", hostId = "host-2", hostLabel = "Lab", startedAt = 300, endedAt = 300),
            record(id = "3", command = "git commit -m test", hostId = "host-1", hostLabel = "Production", startedAt = 200, endedAt = 200)
                .copy(exitCode = 1),
        )
        assertEquals(listOf("2", "3", "1"), HistorySearch.query(records, "").map { it.id })
        assertEquals(listOf("3", "1"), HistorySearch.query(records, "git").map { it.id })
        assertEquals(listOf("2"), HistorySearch.query(records, "dcu").map { it.id }) // fuzzy subsequence
        assertEquals(listOf("3"), HistorySearch.query(records, "git", hostFilter = "host-1", failedOnly = true).map { it.id })
        assertEquals(listOf("2"), HistorySearch.query(records, "", hostFilter = "host-2").map { it.id })
    }
}
