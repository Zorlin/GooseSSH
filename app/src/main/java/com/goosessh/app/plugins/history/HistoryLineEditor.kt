package com.goosessh.app.plugins.history

import java.io.ByteArrayOutputStream

/**
 * Reconstructs the executed command line from raw PTY-bound keystrokes. It only
 * models plain line editing (no remote prompt/readline introspection): backspace,
 * Ctrl-U/Ctrl-C/Ctrl-W/Ctrl-A/Ctrl-E/Ctrl-K, arrows, delete, bracketed paste and
 * local Up/Down recall. Commands submitted on Enter are returned as trimmed text.
 */
class HistoryLineEditor(
    private val historyLimit: Int = 1000,
) {
    private val line = StringBuilder()
    private val history = ArrayDeque<String>()
    private var cursor = 0
    private var historyIndex: Int? = null
    private var draft = ""
    private var escapeState = EscapeState.NONE
    private val csi = StringBuilder()
    private var inPaste = false
    private var pasteLastWasCr = false
    private val utf8 = ByteArrayOutputStream()

    val lineText: String get() = line.toString()
    val cursorIndex: Int get() = cursor
    fun historyCommands(): List<String> = history.toList()

    fun reset() {
        line.clear()
        cursor = 0
        historyIndex = null
        draft = ""
        escapeState = EscapeState.NONE
        csi.clear()
        inPaste = false
        pasteLastWasCr = false
        utf8.reset()
    }

    fun feed(bytes: ByteArray): List<String> {
        val completed = mutableListOf<String>()
        for (raw in bytes) {
            val value = raw.toInt() and 0xFF
            when (escapeState) {
                EscapeState.ESC -> consumeEscapeStart(value)
                EscapeState.CSI -> consumeCsi(value)
                EscapeState.SS3 -> consumeSs3(value)
                EscapeState.NONE -> consumeNormal(value, completed)
            }
        }
        return completed
    }

    private fun consumeNormal(value: Int, completed: MutableList<String>) {
        if (inPaste && value == 0x0A && pasteLastWasCr) {
            pasteLastWasCr = false
            return
        }
        pasteLastWasCr = inPaste && value == 0x0D
        when {
            value == 0x1B -> {
                escapeState = EscapeState.ESC
                csi.clear()
            }
            value == 0x09 -> Unit // Tab completion is not modelled.
            value == 0x03 -> {
                clearLine()
                abandonHistoryNavigation()
            }
            value == 0x15 -> {
                if (cursor > 0) {
                    line.delete(0, cursor)
                    cursor = 0
                }
                abandonHistoryNavigation()
            }
            value == 0x17 -> deleteWordBeforeCursor()
            value == 0x01 -> cursor = 0
            value == 0x05 -> cursor = line.length
            value == 0x0B -> {
                if (cursor < line.length) line.delete(cursor, line.length)
                abandonHistoryNavigation()
            }
            value == 0x7F || value == 0x08 -> deleteBeforeCursor()
            value == 0x0D || value == 0x0A -> {
                if (inPaste) {
                    insertString("\n")
                } else {
                    submit(completed)
                }
            }
            value < 0x20 -> Unit
            value <= 0x7E -> insertString(value.toChar().toString())
            else -> feedUtf8(value)
        }
    }

    private fun consumeEscapeStart(value: Int) {
        when (value) {
            '['.code -> {
                escapeState = EscapeState.CSI
                csi.clear()
            }
            'O'.code -> escapeState = EscapeState.SS3
            else -> escapeState = EscapeState.NONE
        }
    }

    private fun consumeSs3(value: Int) {
        escapeState = EscapeState.NONE
        when (value) {
            'A'.code -> historyPrevious()
            'B'.code -> historyNext()
            'C'.code -> if (cursor < line.length) cursor++
            'D'.code -> if (cursor > 0) cursor--
            'H'.code -> cursor = 0
            'F'.code -> cursor = line.length
        }
    }

    private fun consumeCsi(value: Int) {
        if (value in 0x40..0x7E) {
            csi.append(value.toChar())
            val params = csi.toString()
            escapeState = EscapeState.NONE
            handleCsi(params)
            csi.clear()
        } else {
            csi.append(value.toChar())
            if (csi.length > 32) {
                escapeState = EscapeState.NONE
                csi.clear()
            }
        }
    }

    private fun handleCsi(params: String) {
        when (params) {
            "A" -> historyPrevious()
            "B" -> historyNext()
            "C" -> if (cursor < line.length) cursor++
            "D" -> if (cursor > 0) cursor--
            "H", "1~", "7~" -> cursor = 0
            "F", "4~", "8~" -> cursor = line.length
            "3~" -> {
                if (cursor < line.length) {
                    line.deleteCharAt(cursor)
                    abandonHistoryNavigation()
                }
            }
            "200~" -> inPaste = true
            "201~" -> inPaste = false
        }
    }

    private fun feedUtf8(byte: Int) {
        utf8.write(byte)
        val pending = utf8.toByteArray()
        val expected = when (pending[0].toInt() and 0xFF) {
            in 0xC2..0xDF -> 2
            in 0xE0..0xEF -> 3
            in 0xF0..0xF4 -> 4
            else -> 1
        }
        if (pending.size >= expected) {
            val text = String(pending, 0, expected, Charsets.UTF_8)
            insertString(text)
            utf8.reset()
        }
    }

    private fun insertString(text: String) {
        if (text.isEmpty()) return
        line.insert(cursor, text)
        cursor += text.length
        abandonHistoryNavigation()
    }

    private fun deleteBeforeCursor() {
        if (cursor > 0) {
            line.deleteCharAt(cursor - 1)
            cursor--
            abandonHistoryNavigation()
        }
    }

    private fun deleteWordBeforeCursor() {
        var index = cursor
        while (index > 0 && line[index - 1].isWhitespace()) index--
        while (index > 0 && !line[index - 1].isWhitespace()) index--
        if (index < cursor) {
            line.delete(index, cursor)
            cursor = index
            abandonHistoryNavigation()
        }
    }

    private fun clearLine() {
        line.clear()
        cursor = 0
    }

    private fun abandonHistoryNavigation() {
        historyIndex = null
    }

    private fun historyPrevious() {
        if (history.isEmpty()) return
        val current = historyIndex
        if (current == null) {
            draft = line.toString()
            historyIndex = history.lastIndex
        } else if (current > 0) {
            historyIndex = current - 1
        } else {
            return
        }
        setLineFromHistory(history[historyIndex!!])
    }

    private fun historyNext() {
        val current = historyIndex ?: return
        if (current < history.lastIndex) {
            historyIndex = current + 1
            setLineFromHistory(history[historyIndex!!])
        } else {
            historyIndex = null
            line.clear()
            line.append(draft)
            cursor = line.length
        }
    }

    private fun setLineFromHistory(command: String) {
        line.clear()
        line.append(command)
        cursor = line.length
    }

    private fun submit(completed: MutableList<String>) {
        val command = line.toString().trim()
        clearLine()
        abandonHistoryNavigation()
        draft = ""
        if (command.isNotEmpty()) {
            history.addLast(command)
            while (history.size > historyLimit) history.removeFirst()
            completed += command
        }
    }

    private enum class EscapeState { NONE, ESC, CSI, SS3 }
}
