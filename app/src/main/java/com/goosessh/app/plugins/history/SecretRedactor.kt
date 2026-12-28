package com.goosessh.app.plugins.history

data class RedactionResult(
    val command: String,
    val redacted: Boolean,
)

/**
 * Best-effort redaction of common secret shapes before commands are persisted or
 * exported. This is not a guarantee: unknown secret formats can still slip through.
 */
object SecretRedactor {
    private val pemPattern = Regex(
        "-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?(?:-----END [A-Z0-9 ]*PRIVATE KEY-----|$)",
    )
    private val urlCredentials = Regex("([a-zA-Z][a-zA-Z0-9+.-]*://)([^/\\s:@]+):([^@\\s/]+)@")
    private val bearer = Regex("(?i)\\b(Bearer)\\s+[A-Za-z0-9._~+/=-]{8,}")
    private val tokenPatterns = listOf(
        Regex("\\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}\\b"),
        Regex("\\bgithub_pat_[A-Za-z0-9_]{20,}\\b"),
        Regex("\\bxox[baprs]-[A-Za-z0-9-]{10,}\\b"),
        Regex("\\bsk-(?:proj-)?[A-Za-z0-9_-]{20,}\\b"),
        Regex("\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b"),
        Regex("\\bAIza[0-9A-Za-z_-]{30,}\\b"),
    )
    private val envAssignment = Regex(
        "(?i)\\b([A-Z][A-Z0-9_]*(?:SECRET|TOKEN|PASSWORD|PASS|API_KEY|PRIVATE_KEY)[A-Z0-9_]*)=(\"[^\"]*\"|'[^']*'|[^\\s]+)",
    )
    private val longPasswordArg = Regex("(^|\\s)--password(?:=|\\s+)(\"[^\"]*\"|'[^']*'|[^\\s]+)")
    private val shortPasswordSeparated = Regex("(^|\\s)-p\\s+(\"[^\"]*\"|'[^']*'|[^\\s]+)")
    private val shortPasswordAttached = Regex("(^|\\s)-p(\"[^\"]*\"|'[^']*'|[^\\s=:\"']+)")
    private val userCredentialsArg = Regex(
        "(^|\\s)(--proxy-user|--user|-u)(=|\\s+)?(\"[^\"]*\"|'[^']*'|[^\\s]+)",
    )
    private val databaseClients = setOf(
        "mysql", "mariadb", "mysqldump", "mariadb-dump", "mysqladmin", "mariadb-admin",
        "mysqlimport", "mariadb-import", "mysqlshow", "mariadb-show", "mysqlcheck",
        "mariadb-check", "mysqlpump", "mysqlsh",
    )
    private val commandPrefixes = setOf("sudo", "doas", "env", "command", "time")

    fun redact(command: String): RedactionResult {
        var result = command

        result = pemPattern.replace(result) { match ->
            if (match.value.startsWith("-----BEGIN")) "[REDACTED_PEM]" else match.value
        }
        result = urlCredentials.replace(result) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}:[REDACTED]@"
        }
        result = bearer.replace(result) { match ->
            "${match.groupValues[1]} [REDACTED]"
        }
        for (pattern in tokenPatterns) {
            result = pattern.replace(result, "[REDACTED]")
        }
        result = envAssignment.replace(result) { match ->
            val key = match.groupValues[1]
            if (match.value.startsWith("$key=") && keyAllowsRedaction(key)) {
                "$key=[REDACTED]"
            } else {
                match.value
            }
        }
        result = longPasswordArg.replace(result) { match ->
            val prefix = match.groupValues[1]
            "$prefix--password=[REDACTED]"
        }
        result = userCredentialsArg.replace(result) { match ->
            val redacted = redactCredentialValue(match.groupValues[4])
            if (redacted == null) {
                match.value
            } else {
                "${match.groupValues[1]}${match.groupValues[2]}${match.groupValues[3]}$redacted"
            }
        }
        val databaseClient = executableName(command) in databaseClients
        if (databaseClient) {
            result = shortPasswordSeparated.replace(result) { match ->
                "${match.groupValues[1]}-p [REDACTED]"
            }
        }
        result = shortPasswordAttached.replace(result) { match ->
            val prefix = match.groupValues[1]
            val value = match.groupValues[2].trim('"', '\'')
            if (!databaseClient && isPortLike(value)) {
                match.value
            } else {
                "${prefix}-p[REDACTED]"
            }
        }
        return RedactionResult(result, result != command)
    }

    private fun executableName(command: String): String {
        for (token in command.trim().split(Regex("\\s+"))) {
            if (token.startsWith("-") || token.contains("=")) continue
            val base = token.substringAfterLast('/').lowercase()
            if (base in commandPrefixes) continue
            return base
        }
        return ""
    }

    private fun redactCredentialValue(raw: String): String? {
        val quote = raw.firstOrNull()?.takeIf { it == '"' || it == '\'' }
        val inner = if (quote != null && raw.length >= 2 && raw.last() == quote) {
            raw.substring(1, raw.length - 1)
        } else {
            raw
        }
        val colon = inner.indexOf(':')
        if (colon < 0) return null
        val redacted = inner.substring(0, colon + 1) + "[REDACTED]"
        return if (quote != null) "$quote$redacted$quote" else redacted
    }

    private fun keyAllowsRedaction(key: String): Boolean = key.uppercase().let {
        it.contains("SECRET") || it.contains("TOKEN") || it.contains("PASSWORD") ||
            it.contains("PASS") || it.contains("API_KEY") || it.contains("PRIVATE_KEY")
    }

    private fun isPortLike(value: String): Boolean = Regex("\\d+(?::\\d+)?").matches(value)
}
