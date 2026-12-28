package org.connectbot.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MouseReportingTrackerTest {
    @Test
    fun parsesEnableAndDisableAcrossChunks() {
        val tracker = MouseReportingTracker()
        assertFalse(tracker.reportsMouse)
        val bytes = "\u001B[?1000h\u001B[?1006h".toByteArray()
        // Split in the middle of the first sequence.
        assertFalse(tracker.feed(bytes, 0, 4))
        assertFalse(tracker.reportsMouse)
        assertTrue(tracker.feed(bytes, 4, bytes.size - 4))
        assertTrue(tracker.reportsMouse)
        assertTrue(tracker.sgrEncoding)

        assertTrue(tracker.feed("\u001B[?1000;1006l".toByteArray()))
        assertFalse(tracker.reportsMouse)
        assertFalse(tracker.sgrEncoding)
    }

    @Test
    fun encodesSgrWheelButtons() {
        val tracker = MouseReportingTracker()
        tracker.feed("\u001B[?1000h\u001B[?1006h".toByteArray())
        assertEquals("\u001B[<64;12;5M", String(tracker.encodeWheel(up = true, col = 12, row = 5)!!))
        assertEquals("\u001B[<65;12;5M", String(tracker.encodeWheel(up = false, col = 12, row = 5)!!))
    }

    @Test
    fun encodesLegacyWheelButtons() {
        val tracker = MouseReportingTracker()
        tracker.feed("\u001B[?1000h".toByteArray())
        val seq = tracker.encodeWheel(up = false, col = 2, row = 3)!!
        assertEquals(6, seq.size)
        assertEquals(0x1B, seq[0].toInt())
        assertEquals('['.code, seq[1].toInt())
        assertEquals('M'.code, seq[2].toInt())
        assertEquals(32 + 65, seq[3].toInt() and 0xFF)
    }

    @Test
    fun encodesSgrClickAndDragEvents() {
        val tracker = MouseReportingTracker()
        tracker.feed("\u001B[?1002h\u001B[?1006h".toByteArray())
        assertTrue(tracker.dragReporting)
        assertEquals("\u001B[<0;4;6M", String(tracker.encodeButton(0, true, false, 4, 6)!!))
        assertEquals("\u001B[<32;7;6M", String(tracker.encodeButton(0, true, true, 7, 6)!!))
        assertEquals("\u001B[<0;7;6m", String(tracker.encodeButton(0, false, false, 7, 6)!!))
    }

    @Test
    fun buttonOnlyModeRejectsMotion() {
        val tracker = MouseReportingTracker()
        tracker.feed("\u001B[?1000h\u001B[?1006h".toByteArray())
        assertFalse(tracker.dragReporting)
        assertNull(tracker.encodeButton(0, true, true, 1, 1))
        assertEquals("\u001B[<0;1;1M", String(tracker.encodeButton(0, true, false, 1, 1)!!))
    }

    @Test
    fun legacyClickEncodingUsesReleaseButtonThree() {
        val tracker = MouseReportingTracker()
        tracker.feed("\u001B[?1000h".toByteArray())
        val press = tracker.encodeButton(0, true, false, 1, 1)!!
        assertEquals(32 + 0, press[3].toInt() and 0xFF)
        val release = tracker.encodeButton(0, false, false, 1, 1)!!
        assertEquals(32 + 3, release[3].toInt() and 0xFF)
    }

    @Test
    fun returnsNullWhenMouseReportingDisabled() {
        val tracker = MouseReportingTracker()
        assertNull(tracker.encodeWheel(up = true, col = 1, row = 1))
    }

    @Test
    fun resetSequenceClearsModes() {
        val tracker = MouseReportingTracker()
        tracker.feed("\u001B[?1003h\u001B[?1006h".toByteArray())
        assertTrue(tracker.reportsMouse)
        tracker.feed("\u001Bc".toByteArray())
        assertFalse(tracker.reportsMouse)
        assertFalse(tracker.sgrEncoding)
    }
}
