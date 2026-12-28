package com.goosessh.app.plugins.history

import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Reserved DTO for the future signed remote-agent ingestion path. No agent script,
 * remote injection or network listener is implemented here.
 */
data class SignedAgentEvent(
    val sessionId: String,
    val sequence: Long,
    val payload: ByteArray,
    val mac: ByteArray,
)

sealed interface AgentEventVerificationResult {
    data object Accepted : AgentEventVerificationResult
    data class Rejected(val reason: String) : AgentEventVerificationResult
}

interface AgentEventVerifier {
    fun verify(
        event: SignedAgentEvent,
        sessionNonce: ByteArray,
        lastAcceptedSequence: Long?,
    ): AgentEventVerificationResult
}

/**
 * Verifier for future agent events: out-of-band session nonce, strictly monotonic
 * sequence and HMAC-SHA256 over session id + sequence + payload.
 */
object HmacAgentEventVerifier : AgentEventVerifier {
    fun sign(
        sessionNonce: ByteArray,
        sessionId: String,
        sequence: Long,
        payload: ByteArray,
    ): SignedAgentEvent = SignedAgentEvent(
        sessionId = sessionId,
        sequence = sequence,
        payload = payload.copyOf(),
        mac = computeMac(sessionNonce, sessionId, sequence, payload),
    )

    override fun verify(
        event: SignedAgentEvent,
        sessionNonce: ByteArray,
        lastAcceptedSequence: Long?,
    ): AgentEventVerificationResult {
        if (lastAcceptedSequence != null && event.sequence <= lastAcceptedSequence) {
            return AgentEventVerificationResult.Rejected("non-monotonic sequence")
        }
        val expected = computeMac(sessionNonce, event.sessionId, event.sequence, event.payload)
        if (!MessageDigest.isEqual(expected, event.mac)) {
            return AgentEventVerificationResult.Rejected("invalid HMAC")
        }
        return AgentEventVerificationResult.Accepted
    }

    private fun computeMac(
        sessionNonce: ByteArray,
        sessionId: String,
        sequence: Long,
        payload: ByteArray,
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(sessionNonce, "HmacSHA256"))
        mac.update(sessionId.toByteArray(Charsets.UTF_8))
        mac.update(0)
        mac.update(ByteBuffer.allocate(8).putLong(sequence).array())
        mac.update(0)
        mac.update(payload)
        return mac.doFinal()
    }
}
