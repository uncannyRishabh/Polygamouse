package com.uncanny.polygamouse.data.bluetooth

import com.uncanny.polygamouse.domain.model.ModifierKey

/**
 * Pure Kotlin USB HID report builders and usage table constants.
 * Fully unit-testable with zero Android framework dependencies.
 */
object HidReportEncoder {

    /**
     * Builds a 7-byte mouse report matching [HidDescriptors.REPORT_ID_MOUSE]:
     *  - Byte 0: Button bitmask (bits 0..4 = Left, Right, Middle, Back, Forward)
     *  - Bytes 1..2: Signed 16-bit little-endian X delta (-32767..32767)
     *  - Bytes 3..4: Signed 16-bit little-endian Y delta (-32767..32767)
     *  - Byte 5: Signed 8-bit vertical scroll wheel (-127..127)
     *  - Byte 6: Signed 8-bit horizontal AC Pan (-127..127)
     */
    fun encodeMouseReport(
        buttons: Int,
        deltaX: Int,
        deltaY: Int,
        wheelY: Int = 0,
        panX: Int = 0
    ): ByteArray {
        val clampedX = deltaX.coerceIn(-32767, 32767)
        val clampedY = deltaY.coerceIn(-32767, 32767)
        val clampedWheel = wheelY.coerceIn(-127, 127)
        val clampedPan = panX.coerceIn(-127, 127)

        return byteArrayOf(
            (buttons and 0x1F).toByte(),
            (clampedX and 0xFF).toByte(),
            ((clampedX ushr 8) and 0xFF).toByte(),
            (clampedY and 0xFF).toByte(),
            ((clampedY ushr 8) and 0xFF).toByte(),
            clampedWheel.toByte(),
            clampedPan.toByte()
        )
    }

    /**
     * Builds an 8-byte keyboard report matching [HidDescriptors.REPORT_ID_KEYBOARD]:
     *  - Byte 0: Modifier bitmask (LCtrl..RGui)
     *  - Byte 1: Reserved (0x00)
     *  - Bytes 2..7: Up to 6 simultaneous USB HID key usages (6KRO)
     */
    fun encodeKeyboardReport(
        modifiers: Int,
        keyCodes: List<Int> = emptyList()
    ): ByteArray {
        val report = ByteArray(HidDescriptors.KEYBOARD_REPORT_SIZE)
        report[0] = (modifiers and 0xFF).toByte()
        report[1] = 0
        val count = minOf(keyCodes.size, 6)
        for (i in 0 until count) {
            report[2 + i] = (keyCodes[i] and 0xFF).toByte()
        }
        return report
    }

    fun encodeKeyboardReport(modifiers: Int, singleKey: Int): ByteArray =
        encodeKeyboardReport(modifiers, if (singleKey == 0) emptyList() else listOf(singleKey))

    /**
     * Builds a 2-byte little-endian Consumer Control report matching [HidDescriptors.REPORT_ID_CONSUMER].
     */
    fun encodeConsumerReport(usageId: Int): ByteArray {
        val clamped = usageId.coerceIn(0, 0x03FF)
        return byteArrayOf(
            (clamped and 0xFF).toByte(),
            ((clamped ushr 8) and 0xFF).toByte()
        )
    }

    /**
     * Maps a single printable ASCII character or control character to (modifierMask, hidKeyCode).
     * Returns null if the character cannot be represented on a standard US QWERTY HID keyboard.
     */
    fun charToHidKey(ch: Char): Pair<Int, Int>? {
        val shift = ModifierKey.LEFT_SHIFT.bitMask
        return when (ch) {
            in 'a'..'z' -> 0 to (HidKeys.A + (ch - 'a'))
            in 'A'..'Z' -> shift to (HidKeys.A + (ch - 'A'))
            in '1'..'9' -> 0 to (HidKeys.NUM_1 + (ch - '1'))
            '0' -> 0 to HidKeys.NUM_0
            ' ' -> 0 to HidKeys.SPACE
            '\n', '\r' -> 0 to HidKeys.ENTER
            '\t' -> 0 to HidKeys.TAB
            '\b' -> 0 to HidKeys.BACKSPACE
            '-' -> 0 to HidKeys.MINUS
            '_' -> shift to HidKeys.MINUS
            '=' -> 0 to HidKeys.EQUAL
            '+' -> shift to HidKeys.EQUAL
            '[' -> 0 to HidKeys.LEFT_BRACKET
            '{' -> shift to HidKeys.LEFT_BRACKET
            ']' -> 0 to HidKeys.RIGHT_BRACKET
            '}' -> shift to HidKeys.RIGHT_BRACKET
            '\\' -> 0 to HidKeys.BACKSLASH
            '|' -> shift to HidKeys.BACKSLASH
            ';' -> 0 to HidKeys.SEMICOLON
            ':' -> shift to HidKeys.SEMICOLON
            '\'' -> 0 to HidKeys.APOSTROPHE
            '"' -> shift to HidKeys.APOSTROPHE
            '`' -> 0 to HidKeys.GRAVE
            '~' -> shift to HidKeys.GRAVE
            ',' -> 0 to HidKeys.COMMA
            '<' -> shift to HidKeys.COMMA
            '.' -> 0 to HidKeys.PERIOD
            '>' -> shift to HidKeys.PERIOD
            '/' -> 0 to HidKeys.SLASH
            '?' -> shift to HidKeys.SLASH
            '!' -> shift to HidKeys.NUM_1
            '@' -> shift to HidKeys.NUM_2
            '#' -> shift to HidKeys.NUM_3
            '$' -> shift to HidKeys.NUM_4
            '%' -> shift to HidKeys.NUM_5
            '^' -> shift to HidKeys.NUM_6
            '&' -> shift to HidKeys.NUM_7
            '*' -> shift to HidKeys.NUM_8
            '(' -> shift to HidKeys.NUM_9
            ')' -> shift to HidKeys.NUM_0
            else -> null
        }
    }
}

/** USB HID Usage Page 0x07 (Keyboard/Keypad) constants. */
object HidKeys {
    const val NONE = 0x00
    const val A = 0x04
    const val B = 0x05
    const val C = 0x06
    const val D = 0x07
    const val E = 0x08
    const val F = 0x09
    const val G = 0x0A
    const val H = 0x0B
    const val I = 0x0C
    const val J = 0x0D
    const val K = 0x0E
    const val L = 0x0F
    const val M = 0x10
    const val N = 0x11
    const val O = 0x12
    const val P = 0x13
    const val Q = 0x14
    const val R = 0x15
    const val S = 0x16
    const val T = 0x17
    const val U = 0x18
    const val V = 0x19
    const val W = 0x1A
    const val X = 0x1B
    const val Y = 0x1C
    const val Z = 0x1D

    const val NUM_1 = 0x1E
    const val NUM_2 = 0x1F
    const val NUM_3 = 0x20
    const val NUM_4 = 0x21
    const val NUM_5 = 0x22
    const val NUM_6 = 0x23
    const val NUM_7 = 0x24
    const val NUM_8 = 0x25
    const val NUM_9 = 0x26
    const val NUM_0 = 0x27

    const val ENTER = 0x28
    const val ESC = 0x29
    const val BACKSPACE = 0x2A
    const val TAB = 0x2B
    const val SPACE = 0x2C
    const val MINUS = 0x2D
    const val EQUAL = 0x2E
    const val LEFT_BRACKET = 0x2F
    const val RIGHT_BRACKET = 0x30
    const val BACKSLASH = 0x31
    const val SEMICOLON = 0x33
    const val APOSTROPHE = 0x34
    const val GRAVE = 0x35
    const val COMMA = 0x36
    const val PERIOD = 0x37
    const val SLASH = 0x38
    const val CAPS_LOCK = 0x39

    const val F1 = 0x3A
    const val F2 = 0x3B
    const val F3 = 0x3C
    const val F4 = 0x3D
    const val F5 = 0x3E
    const val F6 = 0x3F
    const val F7 = 0x40
    const val F8 = 0x41
    const val F9 = 0x42
    const val F10 = 0x43
    const val F11 = 0x44
    const val F12 = 0x45

    const val INSERT = 0x49
    const val HOME = 0x4A
    const val PAGE_UP = 0x4B
    const val DELETE = 0x4C
    const val END = 0x4D
    const val PAGE_DOWN = 0x4E
    const val RIGHT_ARROW = 0x4F
    const val LEFT_ARROW = 0x50
    const val DOWN_ARROW = 0x51
    const val UP_ARROW = 0x52
}

/** USB HID Usage Page 0x0C (Consumer) constants. */
object ConsumerUsages {
    const val NONE = 0x0000
    const val BRIGHTNESS_UP = 0x006F
    const val BRIGHTNESS_DOWN = 0x0070
    const val PLAY_PAUSE = 0x00CD
    const val NEXT_TRACK = 0x00B5
    const val PREV_TRACK = 0x00B6
    const val MUTE = 0x00E2
    const val VOLUME_UP = 0x00E9
    const val VOLUME_DOWN = 0x00EA
    const val AC_SEARCH = 0x0221
    const val AC_HOME = 0x0223
    const val AC_BACK = 0x0224
    const val AC_FORWARD = 0x0225
    const val MISSION_CONTROL = 0x029F // macOS Launchpad/Mission Control consumer usage
}
