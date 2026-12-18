package com.mackey.app.bluetooth

import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/**
 * Maps standard characters, numbers, and symbols to USB HID Keycodes
 * and modifier bitmasks recognized by macOS ANSI layout.
 *
 * Also provides high-reliability sequential streaming for Text Input Mode.
 */
object MacKeyMapper {

    data class KeyStroke(
        val modifier: Byte,
        val keycode: Byte
    )

    /**
     * Resolves a character to its corresponding HID modifier and keycode.
     */
    fun charToKeyStroke(char: Char): KeyStroke? {
        val shift = HidConstants.MODIFIER_LEFT_SHIFT
        val none = HidConstants.MODIFIER_NONE

        return when (char) {
            in 'a'..'z' -> KeyStroke(none, (HidConstants.KEY_A + (char - 'a')).toByte())
            in 'A'..'Z' -> KeyStroke(shift, (HidConstants.KEY_A + (char - 'A')).toByte())

            '1' -> KeyStroke(none, HidConstants.KEY_1)
            '2' -> KeyStroke(none, HidConstants.KEY_2)
            '3' -> KeyStroke(none, HidConstants.KEY_3)
            '4' -> KeyStroke(none, HidConstants.KEY_4)
            '5' -> KeyStroke(none, HidConstants.KEY_5)
            '6' -> KeyStroke(none, HidConstants.KEY_6)
            '7' -> KeyStroke(none, HidConstants.KEY_7)
            '8' -> KeyStroke(none, HidConstants.KEY_8)
            '9' -> KeyStroke(none, HidConstants.KEY_9)
            '0' -> KeyStroke(none, HidConstants.KEY_0)

            '!' -> KeyStroke(shift, HidConstants.KEY_1)
            '@' -> KeyStroke(shift, HidConstants.KEY_2)
            '#' -> KeyStroke(shift, HidConstants.KEY_3)
            '$' -> KeyStroke(shift, HidConstants.KEY_4)
            '%' -> KeyStroke(shift, HidConstants.KEY_5)
            '^' -> KeyStroke(shift, HidConstants.KEY_6)
            '&' -> KeyStroke(shift, HidConstants.KEY_7)
            '*' -> KeyStroke(shift, HidConstants.KEY_8)
            '(' -> KeyStroke(shift, HidConstants.KEY_9)
            ')' -> KeyStroke(shift, HidConstants.KEY_0)

            ' ' -> KeyStroke(none, HidConstants.KEY_SPACE)
            '\n' -> KeyStroke(none, HidConstants.KEY_RETURN)
            '\t' -> KeyStroke(none, HidConstants.KEY_TAB)

            '-' -> KeyStroke(none, HidConstants.KEY_MINUS)
            '_' -> KeyStroke(shift, HidConstants.KEY_MINUS)
            '=' -> KeyStroke(none, HidConstants.KEY_EQUAL)
            '+' -> KeyStroke(shift, HidConstants.KEY_EQUAL)
            '[' -> KeyStroke(none, HidConstants.KEY_LEFTBRACE)
            '{' -> KeyStroke(shift, HidConstants.KEY_LEFTBRACE)
            ']' -> KeyStroke(none, HidConstants.KEY_RIGHTBRACE)
            '}' -> KeyStroke(shift, HidConstants.KEY_RIGHTBRACE)
            '\\' -> KeyStroke(none, HidConstants.KEY_BACKSLASH)
            '|' -> KeyStroke(shift, HidConstants.KEY_BACKSLASH)
            ';' -> KeyStroke(none, HidConstants.KEY_SEMICOLON)
            ':' -> KeyStroke(shift, HidConstants.KEY_SEMICOLON)
            '\'' -> KeyStroke(none, HidConstants.KEY_APOSTROPHE)
            '"' -> KeyStroke(shift, HidConstants.KEY_APOSTROPHE)
            '`' -> KeyStroke(none, HidConstants.KEY_GRAVE)
            '~' -> KeyStroke(shift, HidConstants.KEY_GRAVE)
            ',' -> KeyStroke(none, HidConstants.KEY_COMMA)
            '<' -> KeyStroke(shift, HidConstants.KEY_COMMA)
            '.' -> KeyStroke(none, HidConstants.KEY_DOT)
            '>' -> KeyStroke(shift, HidConstants.KEY_DOT)
            '/' -> KeyStroke(none, HidConstants.KEY_SLASH)
            '?' -> KeyStroke(shift, HidConstants.KEY_SLASH)

            else -> null // Unmapped character
        }
    }

    /**
     * Resolves a character to its corresponding HID keycode (ignoring shift/modifiers),
     * used for building custom keyboard shortcuts. Returns null for unsupported characters.
     */
    fun shortcutCharToKeycode(ch: Char): Byte? {
        return when (ch) {
            in 'a'..'z' -> (HidConstants.KEY_A + (ch - 'a')).toByte()
            in 'A'..'Z' -> (HidConstants.KEY_A + (ch - 'A')).toByte()

            '1' -> HidConstants.KEY_1
            '2' -> HidConstants.KEY_2
            '3' -> HidConstants.KEY_3
            '4' -> HidConstants.KEY_4
            '5' -> HidConstants.KEY_5
            '6' -> HidConstants.KEY_6
            '7' -> HidConstants.KEY_7
            '8' -> HidConstants.KEY_8
            '9' -> HidConstants.KEY_9
            '0' -> HidConstants.KEY_0

            ' ' -> HidConstants.KEY_SPACE
            '\n' -> HidConstants.KEY_RETURN
            '\t' -> HidConstants.KEY_TAB

            '-' -> HidConstants.KEY_MINUS
            '=' -> HidConstants.KEY_EQUAL
            '[' -> HidConstants.KEY_LEFTBRACE
            ']' -> HidConstants.KEY_RIGHTBRACE
            '\\' -> HidConstants.KEY_BACKSLASH
            ';' -> HidConstants.KEY_SEMICOLON
            '\'' -> HidConstants.KEY_APOSTROPHE
            '`' -> HidConstants.KEY_GRAVE
            ',' -> HidConstants.KEY_COMMA
            '.' -> HidConstants.KEY_DOT
            '/' -> HidConstants.KEY_SLASH

            else -> null
        }
    }

    /**
     * Packs a standard 8-byte USB HID Keyboard Input Report (modifier, reserved, 6 key slots).
     */
    fun packKeyboardReport(modifier: Byte, activeKeys: Collection<Byte>): ByteArray {
        val report = ByteArray(8)
        report[0] = modifier
        report[1] = 0x00
        var idx = 0
        for (key in activeKeys) {
            if (idx >= 6) break
            if (key != HidConstants.KEY_NONE) {
                report[2 + idx] = key
                idx++
            }
        }
        return report
    }

    /**
     * Streams text safely over Bluetooth HID interrupt pipe to the Mac.
     * Prevents stuck keys, drops, and character collisions.
     *
     * Privacy: Text is processed strictly in memory and discarded immediately.
     */
    suspend fun streamTextToMac(
        text: CharSequence,
        hidManager: HidDeviceManager,
        onProgress: (sent: Int, total: Int) -> Unit = { _, _ -> }
    ): Boolean {
        val normalized = text.toString().replace("\r\n", "\n").replace("\r", "\n")
        val total = normalized.length
        if (total == 0) return true

        var prevKeycode: Byte = HidConstants.KEY_NONE
        var prevModifier: Byte = HidConstants.MODIFIER_NONE

        for (i in 0 until total) {
            if (!coroutineContext.isActive || !hidManager.isConnected()) return false

            val char = normalized[i]
            val stroke = charToKeyStroke(char)
            if (stroke != null) {
                if (prevKeycode != HidConstants.KEY_NONE &&
                    (stroke.keycode == prevKeycode || stroke.modifier != prevModifier)
                ) {
                    delay(12L)
                }

                val downOk = hidManager.sendKeyboardReportAwait(stroke.modifier, byteArrayOf(stroke.keycode))
                if (!downOk) {
                    hidManager.releaseAllKeys()
                    return false
                }
                delay(10L)

                val upOk = hidManager.sendKeyboardReportAwait(HidConstants.MODIFIER_NONE, ByteArray(0))
                if (!upOk) {
                    hidManager.releaseAllKeys()
                    return false
                }
                delay(10L)

                prevKeycode = stroke.keycode
                prevModifier = stroke.modifier
            }

            onProgress(i + 1, total)
        }

        // Final safety check: ensure all buffers clear
        hidManager.releaseAllKeys()
        return true
    }
}

