package org.connectbot.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyControlNormalizationTest {
    private val ctrl = 4
    private val alt = 2
    private val shift = 1

    @Test
    fun ctrlTabDropsCtrlButKeepsOtherModifiers() {
        assertEquals(0, normalizeKeyModifiersForLegacyTab(ctrl, VTermKey.TAB))
        assertEquals(shift, normalizeKeyModifiersForLegacyTab(ctrl or shift, VTermKey.TAB))
        assertEquals(ctrl or alt, normalizeKeyModifiersForLegacyTab(ctrl or alt, VTermKey.ENTER))
    }

    @Test
    fun ctrlLettersMapToLegacyControlCharacters() {
        for ((input, expected) in listOf(
            'i' to 0x09,
            'j' to 0x0A,
            'm' to 0x0D,
            '[' to 0x1B,
            'I' to 0x09,
        )) {
            val modifiers = ctrl
            assertEquals(expected, normalizeCharacterCodepointForLegacyControl(modifiers, input.code))
            assertEquals(0, normalizeCharacterModifiersForLegacyControl(modifiers, input.code))
        }
    }

    @Test
    fun ctrlAltPreservesAltAndLeavesOtherCharsAlone() {
        assertEquals(0x09, normalizeCharacterCodepointForLegacyControl(ctrl or alt, 'i'.code))
        assertEquals(alt, normalizeCharacterModifiersForLegacyControl(ctrl or alt, 'i'.code))
        assertEquals('c'.code, normalizeCharacterCodepointForLegacyControl(ctrl, 'c'.code))
        assertEquals(ctrl, normalizeCharacterModifiersForLegacyControl(ctrl, 'c'.code))
        assertEquals('i'.code, normalizeCharacterCodepointForLegacyControl(0, 'i'.code))
        assertEquals(0, normalizeCharacterModifiersForLegacyControl(0, 'i'.code))
    }

    @Test
    fun ctrlTabCharacterAlsoDropsCtrl() {
        assertEquals('\t'.code, normalizeCharacterCodepointForLegacyControl(ctrl, '\t'.code))
        assertEquals(0, normalizeCharacterModifiersForLegacyControl(ctrl, '\t'.code))
    }
}
