package com.goosessh.app.plugins.history

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * App-private SQLite history store using raw Android SQLite APIs so it can be
 * opened from a plugin-scoped file without exposing an Android Context to plugins.
 * Commands are stored in the encrypted command_cipher column.
 */
class SqliteHistoryStore(private val databaseFile: File) : HistoryRawStore {
    private fun open(): SQLiteDatabase {
        databaseFile.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(databaseFile, null)
        val version = db.version
        when {
            version == 0 -> {
                db.beginTransaction()
                try {
                    db.execSQL(HistorySchema.CREATE_V2)
                    db.version = HistorySchema.CURRENT_VERSION
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
            version < HistorySchema.CURRENT_VERSION -> {
                db.beginTransaction()
                try {
                    HistorySchema.migrate({ sql -> db.execSQL(sql) }, version)
                    db.version = HistorySchema.CURRENT_VERSION
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
        return db
    }

    override fun insert(row: HistoryRow): Boolean {
        val db = open()
        return try {
            val values = ContentValues().apply {
                put("id", row.id)
                put("session_id", row.sessionId)
                put("host_connection_id", row.hostConnectionId)
                put("host_label_nickname", row.hostLabelNickname)
                put("command_cipher", row.commandCipher)
                put("cwd", row.cwd)
                put("exit_code", row.exitCode)
                put("started_at", row.startedAt)
                put("ended_at", row.endedAt)
                put("source", row.source.name.lowercase())
                put("redacted", if (row.redacted) 1 else 0)
            }
            db.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
        } finally {
            db.close()
        }
    }

    override fun update(row: HistoryRow): Boolean {
        val db = open()
        return try {
            val values = ContentValues().apply {
                put("session_id", row.sessionId)
                put("host_connection_id", row.hostConnectionId)
                put("host_label_nickname", row.hostLabelNickname)
                put("command_cipher", row.commandCipher)
                put("cwd", row.cwd)
                put("exit_code", row.exitCode)
                put("started_at", row.startedAt)
                put("ended_at", row.endedAt)
                put("source", row.source.name.lowercase())
                put("redacted", if (row.redacted) 1 else 0)
            }
            db.update(TABLE, values, "id = ?", arrayOf(row.id)) > 0
        } finally {
            db.close()
        }
    }

    override fun allRows(): List<HistoryRow> {
        val db = open()
        return try {
            val rows = mutableListOf<HistoryRow>()
            db.rawQuery(
                "SELECT id, session_id, host_connection_id, host_label_nickname, command_cipher, " +
                    "cwd, exit_code, started_at, ended_at, source, redacted FROM $TABLE ORDER BY started_at ASC",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    rows += HistoryRow(
                        id = cursor.getString(0),
                        sessionId = cursor.getString(1),
                        hostConnectionId = if (cursor.isNull(2)) null else cursor.getString(2),
                        hostLabelNickname = cursor.getString(3),
                        commandCipher = cursor.getString(4),
                        cwd = if (cursor.isNull(5)) null else cursor.getString(5),
                        exitCode = if (cursor.isNull(6)) null else cursor.getInt(6),
                        startedAt = cursor.getLong(7),
                        endedAt = cursor.getLong(8),
                        source = runCatching {
                            HistorySource.valueOf(cursor.getString(9).uppercase())
                        }.getOrDefault(HistorySource.TERMINAL),
                        redacted = cursor.getInt(10) != 0,
                    )
                }
            }
            rows
        } finally {
            db.close()
        }
    }

    override fun clear() {
        val db = open()
        try {
            db.delete(TABLE, null, null)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val TABLE = "history"
    }
}
