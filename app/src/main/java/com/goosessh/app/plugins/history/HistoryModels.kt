package com.goosessh.app.plugins.history

import com.goosessh.app.data.Secret
import com.goosessh.app.data.SecretCodec
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

enum class HistorySource { TERMINAL, AGENT }

data class HistoryRecord(
    val id: String,
    val sessionId: String,
    val hostConnectionId: String?,
    val hostLabelNickname: String,
    val command: String,
    val cwd: String? = null,
    val exitCode: Int? = null,
    val startedAt: Long,
    val endedAt: Long,
    val source: HistorySource = HistorySource.TERMINAL,
    val redacted: Boolean = false,
)

data class HistoryRow(
    val id: String,
    val sessionId: String,
    val hostConnectionId: String?,
    val hostLabelNickname: String,
    val commandCipher: String,
    val cwd: String?,
    val exitCode: Int?,
    val startedAt: Long,
    val endedAt: Long,
    val source: HistorySource,
    val redacted: Boolean,
)

interface HistoryRawStore {
    fun insert(row: HistoryRow): Boolean
    fun update(row: HistoryRow): Boolean
    fun allRows(): List<HistoryRow>
    fun clear()
}

data class HistoryImportResult(
    val imported: Int,
    val skipped: Int,
)

data class HistorySanitizePreview(
    val records: List<HistoryRecord>,
    val changedCount: Int,
)

object HistoryIds {
    fun stableId(sessionId: String, sequence: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$sessionId#$sequence".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }
}

object HistorySchema {
    const val CURRENT_VERSION = 2

    val MIGRATE_V1_TO_V2 = listOf(
        "ALTER TABLE history ADD COLUMN cwd TEXT",
        "ALTER TABLE history ADD COLUMN exit_code INTEGER",
    )

    const val CREATE_V2 = """
        CREATE TABLE IF NOT EXISTS history (
            id TEXT PRIMARY KEY NOT NULL,
            session_id TEXT NOT NULL,
            host_connection_id TEXT,
            host_label_nickname TEXT NOT NULL,
            command_cipher TEXT NOT NULL,
            cwd TEXT,
            exit_code INTEGER,
            started_at INTEGER NOT NULL,
            ended_at INTEGER NOT NULL,
            source TEXT NOT NULL,
            redacted INTEGER NOT NULL
        )
    """

    /** Executes version upgrade statements and returns how many were run. */
    fun migrate(executor: (String) -> Unit, fromVersion: Int): Int {
        var count = 0
        if (fromVersion < 1) {
            executor(CREATE_V2)
            count++
        }
        if (fromVersion == 1) {
            MIGRATE_V1_TO_V2.forEach {
                executor(it)
                count++
            }
        }
        return count
    }
}

object HistorySearch {
    fun query(
        records: List<HistoryRecord>,
        query: String,
        hostFilter: String? = null,
        failedOnly: Boolean = false,
    ): List<HistoryRecord> {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val host = hostFilter?.takeIf { it.isNotBlank() }
        return records
            .filter { record ->
                (host == null || record.hostConnectionId == host) &&
                    (!failedOnly || (record.exitCode != null && record.exitCode != 0)) &&
                    matches(record, tokens)
            }
            .sortedByDescending { it.startedAt }
    }

    private fun matches(record: HistoryRecord, tokens: List<String>): Boolean {
        if (tokens.isEmpty()) return true
        val command = record.command.lowercase()
        val host = record.hostLabelNickname.lowercase()
        return tokens.all { token ->
            command.contains(token) || host.contains(token) || isSubsequence(token, command)
        }
    }

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        var index = 0
        for (candidate in haystack) {
            if (index < needle.length && candidate == needle[index]) index++
        }
        return index == needle.length
    }
}

class HistoryRepository(
    private val store: HistoryRawStore,
    private val codec: SecretCodec,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun add(record: HistoryRecord): Boolean {
        val row = HistoryRow(
            id = record.id,
            sessionId = record.sessionId,
            hostConnectionId = record.hostConnectionId,
            hostLabelNickname = record.hostLabelNickname,
            commandCipher = codec.encrypt(record.command),
            cwd = record.cwd,
            exitCode = record.exitCode,
            startedAt = record.startedAt,
            endedAt = record.endedAt,
            source = record.source,
            redacted = record.redacted,
        )
        return store.insert(row)
    }

    fun all(): List<HistoryRecord> = store.allRows().map { row ->
        val command = when (val secret = codec.decrypt(row.commandCipher)) {
            is Secret.Available -> secret.value
            else -> "[unreadable]"
        }
        HistoryRecord(
            id = row.id,
            sessionId = row.sessionId,
            hostConnectionId = row.hostConnectionId,
            hostLabelNickname = row.hostLabelNickname,
            command = command,
            cwd = row.cwd,
            exitCode = row.exitCode,
            startedAt = row.startedAt,
            endedAt = row.endedAt,
            source = row.source,
            redacted = row.redacted,
        )
    }

    fun search(
        query: String,
        hostFilter: String? = null,
        failedOnly: Boolean = false,
    ): List<HistoryRecord> = HistorySearch.query(all(), query, hostFilter, failedOnly)

    fun clear() = store.clear()

    fun sanitizeStored(): Int {
        var changed = 0
        for (row in store.allRows()) {
            val command = when (val secret = codec.decrypt(row.commandCipher)) {
                is Secret.Available -> secret.value
                else -> continue
            }
            val redaction = SecretRedactor.redact(command)
            if (redaction.command == command) continue
            val updated = row.copy(
                commandCipher = codec.encrypt(redaction.command),
                redacted = row.redacted || redaction.redacted,
            )
            if (store.update(updated)) changed++
        }
        return changed
    }

    fun sanitizePreview(): HistorySanitizePreview {
        var changed = 0
        val sanitized = all().map { record ->
            val redaction = SecretRedactor.redact(record.command)
            if (redaction.redacted && redaction.command != record.command) changed++
            record.copy(
                command = redaction.command,
                redacted = record.redacted || redaction.redacted,
            )
        }
        return HistorySanitizePreview(sanitized, changed)
    }

    fun exportJson(sanitize: Boolean = true): String {
        val records = if (sanitize) sanitizePreview().records else all()
        val root = JSONObject()
        root.put("format", EXPORT_FORMAT)
        root.put("version", EXPORT_VERSION)
        root.put("exported_at", clock())
        root.put("records", JSONArray().apply {
            records.forEach { record -> put(recordToJson(record)) }
        })
        return root.toString(2)
    }

    fun importJson(json: String): HistoryImportResult {
        val root = JSONObject(json)
        if (root.optString("format") != EXPORT_FORMAT) {
            throw IllegalArgumentException("Unsupported history export format")
        }
        val version = root.optInt("version", -1)
        if (version !in 1..EXPORT_VERSION) {
            throw IllegalArgumentException("Unsupported history export version: $version")
        }
        val array = root.optJSONArray("records")
            ?: throw IllegalArgumentException("History export is missing records")
        var imported = 0
        var skipped = 0
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index)
                ?: throw IllegalArgumentException("Malformed history record at index $index")
            val record = parseRecord(obj)
            if (add(record)) imported++ else skipped++
        }
        sanitizeStored()
        return HistoryImportResult(imported, skipped)
    }

    private fun recordToJson(record: HistoryRecord): JSONObject = JSONObject().apply {
        put("id", record.id)
        put("session_id", record.sessionId)
        put("host_connection_id", record.hostConnectionId ?: JSONObject.NULL)
        put("host_label_nickname", record.hostLabelNickname)
        put("command", record.command)
        put("cwd", record.cwd ?: JSONObject.NULL)
        put("exit_code", record.exitCode ?: JSONObject.NULL)
        put("started_at", record.startedAt)
        put("ended_at", record.endedAt)
        put("source", record.source.name.lowercase())
        put("redacted", record.redacted)
    }

    private fun parseRecord(obj: JSONObject): HistoryRecord {
        val id = obj.optString("id")
        if (id.isBlank()) throw IllegalArgumentException("History record is missing id")
        val sessionId = obj.optString("session_id")
        if (sessionId.isBlank()) throw IllegalArgumentException("History record is missing session_id")
        val command = obj.optString("command")
        if (!obj.has("command")) throw IllegalArgumentException("History record is missing command")
        return HistoryRecord(
            id = id,
            sessionId = sessionId,
            hostConnectionId = obj.optString("host_connection_id")
                .takeIf { obj.has("host_connection_id") && !obj.isNull("host_connection_id") && it.isNotBlank() },
            hostLabelNickname = obj.optString("host_label_nickname"),
            command = command,
            cwd = obj.optString("cwd")
                .takeIf { obj.has("cwd") && !obj.isNull("cwd") && it.isNotBlank() },
            exitCode = if (obj.has("exit_code") && !obj.isNull("exit_code")) obj.optInt("exit_code") else null,
            startedAt = obj.optLong("started_at", 0L),
            endedAt = obj.optLong("ended_at", 0L),
            source = runCatching {
                HistorySource.valueOf(obj.optString("source", "terminal").uppercase())
            }.getOrDefault(HistorySource.TERMINAL),
            redacted = obj.optBoolean("redacted", false),
        )
    }

    private companion object {
        const val EXPORT_FORMAT = "goosessh-history"
        const val EXPORT_VERSION = 1
    }
}
