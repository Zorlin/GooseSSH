package org.connectbot.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class WheelScrollAccumulatorTest {
    @Test
    fun accumulatesIntoWheelNotches() {
        val acc = WheelScrollAccumulator(pixelsPerTick = 10f)
        assertEquals(0, acc.addScrollPx(4f))
        assertEquals(1, acc.addScrollPx(6f))
        assertEquals(-1, acc.addScrollPx(-10f))
        assertEquals(0, acc.addScrollPx(-5f))
        assertEquals(-1, acc.addScrollPx(-5f))
    }

    @Test
    fun flingScrollsInCorrectDirectionAndDecays() {
        val fling = MouseWheelFling(pixelsPerTick = 10f)
        // Finger moves up => velocityY negative => content scrolls down (positive ticks).
        assertEquals(1, fling.scrollPxForFrame(velocityY = -1000f, frameSeconds = 0.016f))
        val slower = fling.updateVelocity(-1000f, 0.016f)
        assertEquals(true, kotlin.math.abs(slower) < 1000f)
        assertEquals(true, fling.shouldStop(-100f))
        assertEquals(false, fling.shouldStop(-500f))
    }
}
