package com.goosessh.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        assertEquals("", Secret.BiometricLocked("bio1:ct").plaintext)
        assertEquals("value", Secret.Available("value").plaintext)
        assertEquals(true, Secret.Available("value").isConfigured)
        assertEquals(false, Secret.Available("").isConfigured)
        assertEquals(true, Secret.BiometricLocked("bio1:ct").isConfigured)
        assertEquals(true, Secret.Unreadable("ct").isUnreadable)
        assertEquals(true, Secret.BiometricLocked("bio1:ct").isBiometricLocked)
    }

    @Test
    fun mergePreservesBiometricLockedWhenBlank() {
        val locked = Secret.BiometricLocked("bio1:iv:ct")
        assertEquals(locked, mergeEditedSecret(locked, ""))
        assertEquals(Secret.Available("replacement"), mergeEditedSecret(locked, "replacement"))
    }

    @Test
    fun deviceBoundKeyHelpers() {
        val bound = Secret.DeviceBound("device-alias")
        assertEquals("", bound.plaintext)
        assertTrue(bound.isConfigured)
        assertTrue(bound.isDeviceBound)
        assertFalse(bound.isBiometricLocked)
        assertEquals(bound, mergeEditedSecret(bound, ""))
        assertEquals(Secret.Available("replacement"), mergeEditedSecret(bound, "replacement"))
    }
}
