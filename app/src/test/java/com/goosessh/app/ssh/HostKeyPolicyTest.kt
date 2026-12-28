package com.goosessh.app.ssh

import com.goosessh.app.data.HostKeyRecord
import org.junit.Assert.assertEquals
import org.junit.Test

class HostKeyPolicyTest {
    private fun record(
        host: String = "example.com",
        port: Int = 22,
        algorithm: String = "ssh-ed25519",
        key: String = "ed-key",
    ) = HostKeyRecord(
        host = host,
        port = port,
        algorithm = algorithm,
        keyBase64 = key,
        fingerprintSha256 = "SHA256:test",
    )

    @Test
    fun emptyEndpointIsNewHost() {
        assertEquals(
            HostKeyDecision.NewHost,
            decideHostKey(emptyList(), "example.com", 22, "ssh-ed25519", "ed-key"),
        )
    }

    @Test
    fun exactPinnedKeyIsTrusted() {
        assertEquals(
            HostKeyDecision.Trusted,
            decideHostKey(listOf(record()), "EXAMPLE.com", 22, "ssh-ed25519", "ed-key"),
        )
    }

    @Test
    fun differentAlgorithmAtPinnedEndpointIsChanged() {
        val pinned = listOf(record(algorithm = "ssh-ed25519", key = "ed-key"))
        assertEquals(
            HostKeyDecision.Changed,
            decideHostKey(pinned, "example.com", 22, "ssh-rsa", "rsa-key"),
        )
    }

    @Test
    fun differentKeyWithSameAlgorithmIsChanged() {
        val pinned = listOf(record(algorithm = "ssh-ed25519", key = "old-key"))
        assertEquals(
            HostKeyDecision.Changed,
            decideHostKey(pinned, "example.com", 22, "ssh-ed25519", "new-key"),
        )
    }

    @Test
    fun differentPortIsNewHost() {
        assertEquals(
            HostKeyDecision.NewHost,
            decideHostKey(listOf(record(port = 22)), "example.com", 2222, "ssh-ed25519", "ed-key"),
        )
    }
}
