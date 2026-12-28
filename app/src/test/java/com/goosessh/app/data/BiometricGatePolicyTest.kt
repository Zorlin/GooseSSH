package com.goosessh.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiometricGatePolicyTest {
    @Test
    fun hostGateIsPromptedForStandardDeviceBoundAndCachedKeys() {
        assertTrue(
            BiometricGatePolicy.needsSeparateHostGate(
                connectionRequiresBiometric = true,
                identityPrivateKey = Secret.Available("KEY"),
                keyAlreadyCached = false,
            ),
        )
        assertTrue(
            BiometricGatePolicy.needsSeparateHostGate(
                connectionRequiresBiometric = true,
                identityPrivateKey = Secret.DeviceBound("alias"),
                keyAlreadyCached = false,
            ),
        )
        assertTrue(
            BiometricGatePolicy.needsSeparateHostGate(
                connectionRequiresBiometric = true,
                identityPrivateKey = Secret.BiometricLocked("bio1:iv:ct"),
                keyAlreadyCached = true,
            ),
        )
    }

    @Test
    fun lockedKeyPromptSatisfiesHostGateWhenKeyMustBeDecrypted() {
        assertFalse(
            BiometricGatePolicy.needsSeparateHostGate(
                connectionRequiresBiometric = true,
                identityPrivateKey = Secret.BiometricLocked("bio1:iv:ct"),
                keyAlreadyCached = false,
            ),
        )
    }

    @Test
    fun noHostGateNeverPromptsSeparateGate() {
        assertFalse(
            BiometricGatePolicy.needsSeparateHostGate(
                connectionRequiresBiometric = false,
                identityPrivateKey = Secret.BiometricLocked("bio1:iv:ct"),
                keyAlreadyCached = false,
            ),
        )
    }
}
