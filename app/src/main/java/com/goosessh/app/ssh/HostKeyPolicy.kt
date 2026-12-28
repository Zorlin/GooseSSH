package com.goosessh.app.ssh

import com.goosessh.app.data.HostKeyRecord

internal enum class HostKeyDecision {
    Trusted,
    NewHost,
    Changed,
}

/**
 * Classifies an offered host key against every pinned entry for that host/port.
 * Any existing pin for the endpoint makes a different key a change, even if the
 * server switched key algorithms (for example pinned Ed25519, offered RSA).
 */
internal fun decideHostKey(
    records: List<HostKeyRecord>,
    host: String,
    port: Int,
    algorithm: String,
    keyBase64: String,
): HostKeyDecision {
    val matchingEndpoint = records.filter {
        it.host.equals(host, ignoreCase = true) && it.port == port
    }
    if (matchingEndpoint.isEmpty()) return HostKeyDecision.NewHost
    if (matchingEndpoint.any { it.algorithm == algorithm && it.keyBase64 == keyBase64 }) {
        return HostKeyDecision.Trusted
    }
    return HostKeyDecision.Changed
}
