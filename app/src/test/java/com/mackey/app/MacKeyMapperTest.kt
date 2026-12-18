package com.mackey.app

import com.mackey.app.bluetooth.HidConstants
import com.mackey.app.bluetooth.MacKeyMapper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MacKeyMapperTest {

    @Test
    fun charToKeyStroke_mapsLettersDigitsAndSymbols() {
        assertEquals(
            MacKeyMapper.KeyStroke(HidConstants.MODIFIER_NONE, HidConstants.KEY_A),
            MacKeyMapper.charToKeyStroke('a')
        )
        assertEquals(
            MacKeyMapper.KeyStroke(HidConstants.MODIFIER_LEFT_SHIFT, HidConstants.KEY_Z),
            MacKeyMapper.charToKeyStroke('Z')
        )
        assertEquals(
            MacKeyMapper.KeyStroke(HidConstants.MODIFIER_NONE, HidConstants.KEY_0),
            MacKeyMapper.charToKeyStroke('0')
        )
        assertEquals(
            MacKeyMapper.KeyStroke(HidConstants.MODIFIER_LEFT_SHIFT, HidConstants.KEY_2),
            MacKeyMapper.charToKeyStroke('@')
        )
        assertEquals(
            MacKeyMapper.KeyStroke(HidConstants.MODIFIER_NONE, HidConstants.KEY_SPACE),
            MacKeyMapper.charToKeyStroke(' ')
        )
        assertEquals(
            MacKeyMapper.KeyStroke(HidConstants.MODIFIER_NONE, HidConstants.KEY_RETURN),
            MacKeyMapper.charToKeyStroke('\n')
        )
        assertNull(MacKeyMapper.charToKeyStroke('€'))
    }

    @Test
    fun shortcutCharToKeycode_mapsSupportedCharsAndReturnsNullForUnsupported() {
        assertEquals(HidConstants.KEY_A, MacKeyMapper.shortcutCharToKeycode('a'))
        assertEquals(HidConstants.KEY_A, MacKeyMapper.shortcutCharToKeycode('A'))
        assertEquals(HidConstants.KEY_9, MacKeyMapper.shortcutCharToKeycode('9'))
        assertEquals(HidConstants.KEY_0, MacKeyMapper.shortcutCharToKeycode('0'))
        assertEquals(HidConstants.KEY_SPACE, MacKeyMapper.shortcutCharToKeycode(' '))
        assertEquals(HidConstants.KEY_RETURN, MacKeyMapper.shortcutCharToKeycode('\n'))
        assertEquals(HidConstants.KEY_TAB, MacKeyMapper.shortcutCharToKeycode('\t'))
        assertEquals(HidConstants.KEY_MINUS, MacKeyMapper.shortcutCharToKeycode('-'))
        assertEquals(HidConstants.KEY_EQUAL, MacKeyMapper.shortcutCharToKeycode('='))
        assertEquals(HidConstants.KEY_LEFTBRACE, MacKeyMapper.shortcutCharToKeycode('['))
        assertEquals(HidConstants.KEY_RIGHTBRACE, MacKeyMapper.shortcutCharToKeycode(']'))
        assertEquals(HidConstants.KEY_BACKSLASH, MacKeyMapper.shortcutCharToKeycode('\\'))
        assertEquals(HidConstants.KEY_SEMICOLON, MacKeyMapper.shortcutCharToKeycode(';'))
        assertEquals(HidConstants.KEY_APOSTROPHE, MacKeyMapper.shortcutCharToKeycode('\''))
        assertEquals(HidConstants.KEY_GRAVE, MacKeyMapper.shortcutCharToKeycode('`'))
        assertEquals(HidConstants.KEY_COMMA, MacKeyMapper.shortcutCharToKeycode(','))
        assertEquals(HidConstants.KEY_DOT, MacKeyMapper.shortcutCharToKeycode('.'))
        assertEquals(HidConstants.KEY_SLASH, MacKeyMapper.shortcutCharToKeycode('/'))

        assertNull(MacKeyMapper.shortcutCharToKeycode('!'))
        assertNull(MacKeyMapper.shortcutCharToKeycode('€'))
    }

    @Test
    fun packKeyboardReport_packsModifierAndCapsAtSixKeys() {
        val emptyReport = MacKeyMapper.packKeyboardReport(HidConstants.MODIFIER_LEFT_GUI, emptyList())
        assertArrayEquals(
            byteArrayOf(HidConstants.MODIFIER_LEFT_GUI, 0, 0, 0, 0, 0, 0, 0),
            emptyReport
        )

        val eightKeys = listOf(
            HidConstants.KEY_A,
            HidConstants.KEY_B,
            HidConstants.KEY_C,
            HidConstants.KEY_D,
            HidConstants.KEY_E,
            HidConstants.KEY_F,
            HidConstants.KEY_G,
            HidConstants.KEY_H
        )
        val cappedReport = MacKeyMapper.packKeyboardReport(HidConstants.MODIFIER_LEFT_SHIFT, eightKeys)
        assertArrayEquals(
            byteArrayOf(
                HidConstants.MODIFIER_LEFT_SHIFT,
                0x00,
                HidConstants.KEY_A,
                HidConstants.KEY_B,
                HidConstants.KEY_C,
                HidConstants.KEY_D,
                HidConstants.KEY_E,
                HidConstants.KEY_F
            ),
            cappedReport
        )
    }
}
