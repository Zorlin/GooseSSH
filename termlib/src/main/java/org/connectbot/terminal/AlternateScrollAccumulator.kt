package org.connectbot.terminal

import kotlin.math.abs

/**
 * Turns touch drag distance in an alternate-screen app into PageUp/PageDown keys.
 * Page keys are understood by pagers and TUIs such as OpenCode, whereas arrow keys
 * are often bound to prompt history in those apps.
 */
internal class AlternateScrollAccumulator(private val stepPx: Float) {
    private var pendingPx = 0f

    init {
        require(stepPx > 0f) { "stepPx must be positive" }
    }

    fun reset() {
        pendingPx = 0f
    }

    /**
     * @param scrollPx positive to scroll down (content moves up), negative to scroll up.
     * @return zero or more VTermKey page keys to dispatch, in drag order.
     */
    fun addScrollPx(scrollPx: Float): List<Int> {
        pendingPx += scrollPx
        val ticks = (pendingPx / stepPx).toInt()
        if (ticks == 0) return emptyList()
        pendingPx -= ticks * stepPx
        val key = if (ticks > 0) VTermKey.PAGEDOWN else VTermKey.PAGEUP
        return List(abs(ticks)) { key }
    }
}
