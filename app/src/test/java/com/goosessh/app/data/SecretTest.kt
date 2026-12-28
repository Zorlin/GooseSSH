package com.goosessh.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SecretTest {
    @Test
    fun mergeEditedSecretPreservesUnreadableWhenInputBlank() {
        val original = Secret.Unreadable("enc1:iv:cipher")
        assertEquals(original, mergeEditedSecret(original, ""))
    }

    @Test
    fun mergeEditedSecretReplacesUnreadableWhenInputProvided() {
        val original = Secret.Unreadable("enc1:iv:cipher")
        assertEquals(Secret.Available("new"), mergeEditedSecret(original, "new"))
    }

    @Test
    fun mergeEditedSecretClearsAvailableWhenInputBlank() {
        assertEquals(Secret.Absent, mergeEditedSecret(Secret.Available("old"), ""))
        assertEquals(Secret.Absent, mergeEditedSecret(Secret.Absent, ""))
    }

    @Test
    fun plaintextAndConfiguredHelpers() {
        assertEquals("", Secret.Absent.plaintext)
        assertEquals("", Secret.Unreadable("ct").plaintext)
        assertEquals("value", Secret.Available("value").plaintext)
        assertEquals(true, Secret.Available("value").isConfigured)
        assertEquals(false, Secret.Available("").isConfigured)
        assertEquals(true, Secret.Unreadable("ct").isUnreadable)
    }
}
