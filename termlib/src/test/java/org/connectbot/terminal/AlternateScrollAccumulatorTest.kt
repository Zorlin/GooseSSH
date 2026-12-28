package org.connectbot.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class AlternateScrollAccumulatorTest {
    @Test
    fun emitsPageDownForUpwardScrollPastStep() {
        val acc = AlternateScrollAccumulator(stepPx = 10f)
        assertEquals(emptyList<Int>(), acc.addScrollPx(4f))
        assertEquals(listOf(VTermKey.PAGEDOWN), acc.addScrollPx(6f))
        assertEquals(emptyList<Int>(), acc.addScrollPx(3f))
        assertEquals(listOf(VTermKey.PAGEDOWN), acc.addScrollPx(7f))
    }

    @Test
    fun emitsPageUpForDownwardScroll() {
        val acc = AlternateScrollAccumulator(stepPx = 10f)
        assertEquals(listOf(VTermKey.PAGEUP), acc.addScrollPx(-10f))
        assertEquals(listOf(VTermKey.PAGEUP, VTermKey.PAGEUP), acc.addScrollPx(-25f))
    }

    @Test
    fun directionChangeCarriesRemainder() {
        val acc = AlternateScrollAccumulator(stepPx = 10f)
        assertEquals(listOf(VTermKey.PAGEDOWN), acc.addScrollPx(14f))
        // 4px remainder + 17px down = -13px => one PAGEUP and -3px remainder.
        assertEquals(listOf(VTermKey.PAGEUP), acc.addScrollPx(-17f))
        assertEquals(emptyList<Int>(), acc.addScrollPx(12f))
    }

    @Test
    fun resetClearsPendingDistance() {
        val acc = AlternateScrollAccumulator(stepPx = 10f)
        acc.addScrollPx(9f)
        acc.reset()
        assertEquals(emptyList<Int>(), acc.addScrollPx(1f))
        assertEquals(listOf(VTermKey.PAGEDOWN), acc.addScrollPx(9f))
    }
}
