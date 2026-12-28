package org.connectbot.terminal

/**
 * Watches DECSET/DECRST private-mode sequences (CSI ? Pm ; ... h/l) for mouse
 * tracking modes (9, 1000, 1002, 1003) and SGR encoding (1006).
 */
internal class MouseReportingTracker {
    private var state = 0
    private val params = StringBuilder()

    private var x10 = false
    private var press = false
    private var buttonDrag = false
    private var anyDrag = false
    private var sgr = false

    val reportsMouse: Boolean get() = x10 || press || buttonDrag || anyDrag
    val dragReporting: Boolean get() = buttonDrag || anyDrag
    val sgrEncoding: Boolean get() = sgr

    /**
     * Consume bytes from the terminal output stream. Returns true if any tracked
     * mode changed. Safe across chunk boundaries.
     */
    fun feed(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Boolean {
        var changed = false
        val end = offset + length
        var i = offset
        while (i < end) {
            val b = data[i].toInt() and 0xFF
            when (state) {
                0 -> if (b == ESC) state = 1
                1 -> when (b) {
                    '['.code -> state = 2
                    'c'.code -> {
                        if (x10 || press || buttonDrag || anyDrag || sgr) changed = true
                        x10 = false
                        press = false
                        buttonDrag = false
                        anyDrag = false
                        sgr = false
                        state = 0
                    }
                    ESC -> state = 1
                    else -> state = 0
                }
                2 -> when (b) {
                    '?'.code -> {
                        params.clear()
                        state = 3
                    }
                    ESC -> state = 1
                    else -> state = 0
                }
                3 -> when {
                    b in '0'.code..'9'.code || b == ';'.code -> params.append(b.toChar())
                    b == 'h'.code || b == 'l'.code -> {
                        val enable = b == 'h'.code
                        for (token in params.split(';')) {
                            val mode = token.toIntOrNull() ?: continue
                            val previous = when (mode) {
                                9 -> x10
                                1000 -> press
                                1002 -> buttonDrag
                                1003 -> anyDrag
                                1006 -> sgr
                                else -> null
                            }
                            if (previous != null && previous != enable) {
                                changed = true
                                when (mode) {
                                    9 -> x10 = enable
                                    1000 -> press = enable
                                    1002 -> buttonDrag = enable
                                    1003 -> anyDrag = enable
                                    1006 -> sgr = enable
                                }
                            }
                        }
                        state = 0
                    }
                    b == ESC -> state = 1
                    else -> state = 0
                }
            }
            i++
        }
        return changed
    }

    fun encodeWheel(up: Boolean, col: Int, row: Int): ByteArray? {
        if (!reportsMouse) return null
        val button = if (up) 64 else 65
        val safeCol = col.coerceAtLeast(1)
        val safeRow = row.coerceAtLeast(1)
        return if (sgr) {
            "\u001B[<$button;$safeCol;${safeRow}M".toByteArray(Charsets.US_ASCII)
        } else {
            // Legacy X10/X11 button encoding: 1-based coords plus 32.
            byteArrayOf(
                ESC.toByte(),
                '['.code.toByte(),
                'M'.code.toByte(),
                (32 + button).coerceAtMost(255).toByte(),
                (32 + safeCol).coerceAtMost(255).toByte(),
                (32 + safeRow).coerceAtMost(255).toByte(),
            )
        }
    }

    /**
     * Encode a click/mouse-button event. [button] is 0 for the left button;
     * [pressed] is false for release; [motion] marks a drag/motion event.
     */
    fun encodeButton(
        button: Int,
        pressed: Boolean,
        motion: Boolean,
        col: Int,
        row: Int,
    ): ByteArray? {
        if (!reportsMouse) return null
        if (motion && !dragReporting) return null
        val safeCol = col.coerceAtLeast(1)
        val safeRow = row.coerceAtLeast(1)
        return if (sgr) {
            val code = if (motion) 32 + button else button
            val final = if (pressed) 'M' else 'm'
            "\u001B[<$code;$safeCol;${safeRow}$final".toByteArray(Charsets.US_ASCII)
        } else {
            val code = when {
                !pressed -> 3
                motion -> 32 + button
                else -> button
            }
            byteArrayOf(
                ESC.toByte(),
                '['.code.toByte(),
                'M'.code.toByte(),
                (32 + code).coerceAtMost(255).toByte(),
                (32 + safeCol).coerceAtMost(255).toByte(),
                (32 + safeRow).coerceAtMost(255).toByte(),
            )
        }
    }

    fun reset() {
        state = 0
        params.clear()
        x10 = false
        press = false
        buttonDrag = false
        anyDrag = false
        sgr = false
    }

    private companion object {
        const val ESC = 0x1B
    }
}
