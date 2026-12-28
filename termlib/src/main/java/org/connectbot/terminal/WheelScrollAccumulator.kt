package org.connectbot.terminal

import kotlin.math.abs

/**
 * Converts touch-drag distance into discrete mouse-wheel notches for alternate-screen
 * apps that requested mouse reporting.
 */
internal class WheelScrollAccumulator(private val pixelsPerTick: Float) {
    private var pendingPx = 0f

    init {
        require(pixelsPerTick > 0f) { "pixelsPerTick must be positive" }
    }

    fun reset() {
        pendingPx = 0f
    }

    /**
     * @param scrollPx positive to scroll down (content moves up), negative to scroll up.
     * @return signed number of wheel notches; negative = wheel up, positive = wheel down.
     */
    fun addScrollPx(scrollPx: Float): Int {
        pendingPx += scrollPx
        val ticks = (pendingPx / pixelsPerTick).toInt()
        if (ticks != 0) pendingPx -= ticks * pixelsPerTick
        return ticks
    }
}

internal class MouseWheelFling(private val pixelsPerTick: Float) {
    private val accumulator = WheelScrollAccumulator(pixelsPerTick)

    fun reset() = accumulator.reset()

    fun scrollPxForFrame(velocityY: Float, frameSeconds: Float): Int =
        accumulator.addScrollPx(-velocityY * frameSeconds)

    fun updateVelocity(velocityY: Float, frameSeconds: Float, decayPerSecond: Float = 7.0f): Float {
        val factor = kotlin.math.exp(-decayPerSecond * frameSeconds)
        return velocityY * factor
    }

    fun shouldStop(velocityY: Float, minPixelsPerSecond: Float = 180f): Boolean = abs(velocityY) < minPixelsPerSecond
}
