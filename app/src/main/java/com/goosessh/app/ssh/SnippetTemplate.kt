package com.goosessh.app.ssh

import com.goosessh.app.data.SessionSpec

private val SNIPPET_VARIABLE = Regex("\\{\\{\\s*([A-Za-z0-9_]+)\\s*\\}\\}")

/**
 * Expands simple {{variable}} placeholders in snippets using the active session spec.
 * Unknown placeholders are left untouched so shell syntax is not accidentally mangled.
 */
internal fun expandSnippetVariables(template: String, spec: SessionSpec): String {
    val values = mapOf(
        "host" to spec.host,
        "port" to spec.port.toString(),
        "username" to spec.username,
        "nickname" to spec.nickname.ifBlank { spec.host },
        "connection" to spec.nickname.ifBlank { spec.host },
    )
    return SNIPPET_VARIABLE.replace(template) { match ->
        val key = match.groupValues[1].lowercase()
        values[key] ?: match.value
    }
}
