package org.connectbot.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class OscParserTest {
    @Test
    fun osc52Base64PayloadIsDecodedOnce() {
        val actions = OscParser().parse(52, "c;dGVzdA==", 0, 0, 80)
        val copy = actions.single() as OscParser.Action.ClipboardCopy
        assertEquals("c", copy.selection)
        assertEquals("test", copy.data)
    }
}
