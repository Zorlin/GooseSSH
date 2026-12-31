package com.goosessh.app.plugins.history

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryLineEditorTest {
    private fun esc(vararg rest: Int): ByteArray = byteArrayOf(0x1b) + ByteArray(rest.size) { rest[it].toByte() }

    @Test
    fun reconstructsBackspaceAndSubmit() {
        val editor = HistoryLineEditor()
        val completed = editor.feed("ls -lax".toByteArray() + byteArrayOf(0x7f) + "\r".toByteArray())
        assertEquals(listOf("ls -la"), completed)
        assertEquals("", editor.lineText)
    }

    @Test
    fun ctrlUClearsBeforeCursorAndCtrlCAborts() {
        val editor = HistoryLineEditor()
        editor.feed("echo secret".toByteArray())
        editor.feed(byteArrayOf(0x15))
        assertEquals("", editor.lineText)
        val completed = editor.feed("pwd\r".toByteArray())
        assertEquals(listOf("pwd"), completed)

        editor.feed("rm -rf /tmp/x".toByteArray())
        editor.feed(byteArrayOf(0x03))
        assertEquals("", editor.lineText)
        assertEquals(emptyList<String>(), editor.feed("\r".toByteArray()))
    }

    @Test
    fun arrowKeysMoveCursorEditAndRecallHistory() {
        val editor = HistoryLineEditor()
        assertEquals(listOf("first"), editor.feed("first\r".toByteArray()))
        assertEquals(listOf("second"), editor.feed("second\r".toByteArray()))

        // Up recalls previous commands; Down returns to the draft.
        editor.feed(esc('['.code, 'A'.code))
        assertEquals("second", editor.lineText)
        editor.feed(esc('['.code, 'A'.code))
        assertEquals("first", editor.lineText)
        editor.feed(esc('['.code, 'B'.code))
        assertEquals("second", editor.lineText)
        editor.feed(esc('['.code, 'B'.code))
        assertEquals("", editor.lineText)

        // Left/right editing and delete.
        editor.feed("abc".toByteArray())
        editor.feed(esc('['.code, 'D'.code))
        editor.feed("X".toByteArray())
        assertEquals("abXc", editor.lineText)
        editor.feed(esc('['.code, '3'.code, '~'.code))
        assertEquals("abX", editor.lineText)
    }

    @Test
    fun bracketedPasteAndSplitUtf8AndSplitEscape() {
        val editor = HistoryLineEditor()
        editor.feed(esc('['.code, '2'.code, '0'.code, '0'.code, '~'.code))
        editor.feed("echo hi".toByteArray())
        editor.feed(esc('['.code, '2'.code, '0'.code, '1'.code, '~'.code))
        assertEquals("echo hi", editor.lineText)

        editor.feed(byteArrayOf(0x20, 0xE2.toByte()))
        editor.feed(byteArrayOf(0x82.toByte(), 0xAC.toByte(), 0x0d))
        assertEquals(listOf("echo hi €"), editor.historyCommands())

        // Split escape sequence: left arrow then backspace.
        editor.feed("xy".toByteArray())
        editor.feed(byteArrayOf(0x1b))
        editor.feed(byteArrayOf('['.code.toByte()))
        editor.feed(byteArrayOf('D'.code.toByte()))
        editor.feed(byteArrayOf(0x7f))
        assertEquals("y", editor.lineText)
    }

    @Test
    fun editingRecalledHistoryWithBackspaceKeepsEditedLine() {
        val editor = HistoryLineEditor()
        editor.feed("one\r".toByteArray())
        editor.feed("two\r".toByteArray())
        editor.feed(esc('['.code, 'A'.code))
        assertEquals("two", editor.lineText)
        editor.feed(byteArrayOf(0x7f))
        assertEquals("tw", editor.lineText)
        editor.feed(esc('['.code, 'B'.code))
        assertEquals("tw", editor.lineText)
    }

    @Test
    fun bracketedPasteTreatsCrLfAsOneNewline() {
        val editor = HistoryLineEditor()
        editor.feed(esc('['.code, '2'.code, '0'.code, '0'.code, '~'.code))
        editor.feed("echo one\r\necho two\r\necho three".toByteArray())
        editor.feed(esc('['.code, '2'.code, '0'.code, '1'.code, '~'.code))
        assertEquals("echo one\necho two\necho three", editor.lineText)

        val split = HistoryLineEditor()
        split.feed(esc('['.code, '2'.code, '0'.code, '0'.code, '~'.code))
        split.feed("a\r".toByteArray())
        split.feed("\nb".toByteArray())
        split.feed(esc('['.code, '2'.code, '0'.code, '1'.code, '~'.code))
        assertEquals("a\nb", split.lineText)
    }

    @Test
    fun onlyNonBlankCommandsEnterHistory() {
        val editor = HistoryLineEditor()
        assertEquals(emptyList<String>(), editor.feed("   \r".toByteArray()))
        assertEquals(listOf("ls"), editor.feed("ls\r".toByteArray()))
        assertEquals(listOf("ls"), editor.historyCommands())
    }
}
