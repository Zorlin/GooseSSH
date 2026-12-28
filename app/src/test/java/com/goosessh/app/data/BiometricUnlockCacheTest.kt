package com.goosessh.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BiometricUnlockCacheTest {
    @Test
    fun fifteenMinuteEntryExpires() {
        var now = 1_000L
        val cache = BiometricUnlockCache(clock = { now })
        cache.put("id", "KEY", BiometricUnlockDuration.FIFTEEN_MINUTES)
        assertEquals("KEY", cache.get("id"))
        now += 14L * 60L * 1000L
        assertEquals("KEY", cache.get("id"))
        now += 60L * 1000L
        assertNull(cache.get("id"))
    }

    @Test
    fun untilClosedEntrySurvivesTime() {
        var now = 1_000L
        val cache = BiometricUnlockCache(clock = { now })
        cache.put("id", "KEY", BiometricUnlockDuration.UNTIL_CLOSED)
        now += 365L * 24L * 60L * 60L * 1000L
        assertEquals("KEY", cache.get("id"))
        cache.clear()
        assertNull(cache.get("id"))
    }
}
