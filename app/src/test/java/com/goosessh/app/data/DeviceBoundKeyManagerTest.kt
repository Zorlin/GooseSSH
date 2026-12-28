package com.goosessh.app.data

import org.connectbot.sshlib.SshSigning
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PSSParameterSpec

class DeviceBoundKeyManagerTest {
    private fun readSshString(bytes: ByteArray, offset: Int): Pair<ByteArray, Int> {
        val length = ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
        val start = offset + 4
        return bytes.copyOfRange(start, start + length) to (start + length)
    }

    @Test
    fun ecdsaP256PublicKeyEncodingMatchesSshlib() {
        val generator = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }
        val pair = generator.generateKeyPair()
        val encoded = DeviceBoundKeyManager.encodeSshPublicKey(pair.public)
        val expected = SshSigning.encodePublicKey(pair)
        assertEquals("ecdsa-sha2-nistp256", encoded.algorithmName)
        assertArrayEquals(expected.publicKeyBlob, encoded.blob)
    }

    @Test
    fun rsaPublicKeyEncodingMatchesSshlib() {
        val generator = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val pair = generator.generateKeyPair()
        val encoded = DeviceBoundKeyManager.encodeSshPublicKey(pair.public)
        val expected = SshSigning.encodePublicKey(pair)
        assertEquals("ssh-rsa", encoded.algorithmName)
        assertArrayEquals(expected.publicKeyBlob, encoded.blob)
    }

    @Test
    fun ecdsaSignatureEncodingVerifiesWithJca() {
        val generator = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }
        val pair = generator.generateKeyPair()
        val data = "goosessh-auth-data".toByteArray()
        val signer = Signature.getInstance("SHA256withECDSA").apply {
            initSign(pair.private)
            update(data)
        }
        val sshSignature = DeviceBoundKeyManager.encodeSshSignature("ecdsa-sha2-nistp256", signer.sign())

        val (algorithm, rest) = readSshString(sshSignature, 0)
        assertEquals("ecdsa-sha2-nistp256", algorithm.toString(Charsets.US_ASCII))
        val (blob, end) = readSshString(sshSignature, rest)
        assertEquals(sshSignature.size, end)
        val (rBytes, afterR) = readSshString(blob, 0)
        val (sBytes, afterS) = readSshString(blob, afterR)
        assertEquals(blob.size, afterS)
        val range = BigInteger(1, rBytes) to BigInteger(1, sBytes)

        val der = derEncodeEcdsa(range.first, range.second)
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(pair.public)
        verifier.update(data)
        assertTrue(verifier.verify(der))
    }

    @Test
    fun rsaSignatureEncodingVerifiesWithJca() {
        val generator = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val pair = generator.generateKeyPair()
        val data = "goosessh-auth-data".toByteArray()
        val signer = Signature.getInstance("SHA512withRSA").apply {
            initSign(pair.private)
            update(data)
        }
        val sshSignature = DeviceBoundKeyManager.encodeSshSignature("rsa-sha2-512", signer.sign())

        val (algorithm, rest) = readSshString(sshSignature, 0)
        assertEquals("rsa-sha2-512", algorithm.toString(Charsets.US_ASCII))
        val (rawSignature, end) = readSshString(sshSignature, rest)
        assertEquals(sshSignature.size, end)
        val verifier = Signature.getInstance("SHA512withRSA")
        verifier.initVerify(pair.public)
        verifier.update(data)
        assertTrue(verifier.verify(rawSignature))
    }

    private fun derEncodeEcdsa(r: BigInteger, s: BigInteger): ByteArray {
        fun integer(value: BigInteger): ByteArray {
            val raw = value.toByteArray()
            return byteArrayOf(0x02) + length(raw.size) + raw
        }
        val body = integer(r) + integer(s)
        return byteArrayOf(0x30) + length(body.size) + body
    }

    private fun length(size: Int): ByteArray =
        if (size < 128) byteArrayOf(size.toByte()) else byteArrayOf(0x81.toByte(), size.toByte())
}
