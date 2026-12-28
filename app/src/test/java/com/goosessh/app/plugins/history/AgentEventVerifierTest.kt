package com.goosessh.app.plugins.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentEventVerifierTest {
    private val nonce = "out-of-band-session-nonce".toByteArray()
    private val payload = """{"command":"ls -la","sequence":1}""".toByteArray()

    @Test
    fun acceptsGenuineMonotonicSignedEvent() {
        val event = HmacAgentEventVerifier.sign(nonce, "session-1", 1, payload)
        assertEquals(AgentEventVerificationResult.Accepted, HmacAgentEventVerifier.verify(event, nonce, null))
        assertEquals(AgentEventVerificationResult.Accepted, HmacAgentEventVerifier.verify(event, nonce, 0))
    }

    @Test
    fun rejectsTamperedPayloadWrongNonceAndReplayedSequence() {
        val event = HmacAgentEventVerifier.sign(nonce, "session-1", 2, payload)
        assertTrue(HmacAgentEventVerifier.verify(event.copy(payload = "tampered".toByteArray()), nonce, 1) is AgentEventVerificationResult.Rejected)
        assertTrue(HmacAgentEventVerifier.verify(event, "wrong".toByteArray(), 1) is AgentEventVerificationResult.Rejected)
        assertTrue(HmacAgentEventVerifier.verify(event, nonce, 2) is AgentEventVerificationResult.Rejected)
        val older = HmacAgentEventVerifier.sign(nonce, "session-1", 1, payload)
        assertTrue(HmacAgentEventVerifier.verify(older, nonce, 2) is AgentEventVerificationResult.Rejected)
    }
}
