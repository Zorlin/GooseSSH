package com.goosessh.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    @Test
    fun roundTripsPayloadWithPassphrase() {
        val pass = "correct horse battery staple".toCharArray()
        val envelope = BackupCrypto.encrypt(pass, "{\"secret\":\"value\"}", iterations = 10_000)
        assertTrue(envelope.contains("\"format\": \"goosessh-backup\""))
        assertEquals("{\"secret\":\"value\"}", BackupCrypto.decrypt(pass, envelope))
    }

    @Test
    fun wrongPassphraseFails() {
        val envelope = BackupCrypto.encrypt("right".toCharArray(), "payload", iterations = 10_000)
        assertThrows(BackupFormatException::class.java) {
            BackupCrypto.decrypt("wrong".toCharArray(), envelope)
        }
    }

    @Test
    fun tamperedEnvelopeFails() {
        val envelope = BackupCrypto.encrypt("pass".toCharArray(), "payload", iterations = 10_000)
        val tampered = envelope.replace("\"ciphertext\": \"", "\"ciphertext\": \"AA")
        assertThrows(BackupFormatException::class.java) {
            BackupCrypto.decrypt("pass".toCharArray(), tampered)
        }
    }

    @Test
    fun garbageInputFailsCleanly() {
        assertThrows(BackupFormatException::class.java) {
            BackupCrypto.decrypt("pass".toCharArray(), "not json")
        }
    }
}
