package com.uncanny.polygamouse

import com.uncanny.polygamouse.data.bluetooth.ConsumerUsages
import com.uncanny.polygamouse.data.bluetooth.HidDescriptors
import com.uncanny.polygamouse.data.bluetooth.HidKeys
import com.uncanny.polygamouse.data.bluetooth.HidReportEncoder
import com.uncanny.polygamouse.domain.model.ModifierKey
import com.uncanny.polygamouse.domain.model.MouseButtons
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HidReportEncoderTest {

    @Test
    fun mouseReport_encodes16BitDeltasAndButtonsCorrectly() {
        val report = HidReportEncoder.encodeMouseReport(
            buttons = MouseButtons.LEFT or MouseButtons.FORWARD,
            deltaX = 300,   // 0x012C -> LE: 0x2C, 0x01
            deltaY = -120,  // 0xFF88 -> LE: 0x88, 0xFF
            wheelY = 2,
            panX = -3
        )
        assertEquals(HidDescriptors.MOUSE_REPORT_SIZE, report.size)
        assertEquals(0x11, report[0].toInt() and 0xFF)
        assertEquals(0x2C, report[1].toInt() and 0xFF)
        assertEquals(0x01, report[2].toInt() and 0xFF)
        assertEquals(0x88, report[3].toInt() and 0xFF)
        assertEquals(0xFF, report[4].toInt() and 0xFF)
        assertEquals(2, report[5].toInt())
        assertEquals(-3, report[6].toInt())
    }

    @Test
    fun mouseReport_clampsOutOfRangeValues() {
        val report = HidReportEncoder.encodeMouseReport(
            buttons = 0xFF,
            deltaX = 99999,
            deltaY = -99999,
            wheelY = 500,
            panX = -500
        )
        assertEquals(0x1F, report[0].toInt() and 0xFF)
        assertEquals(0xFF, report[1].toInt() and 0xFF)
        assertEquals(0x7F, report[2].toInt() and 0xFF)
        assertEquals(0x01, report[3].toInt() and 0xFF)
        assertEquals(0x80, report[4].toInt() and 0xFF)
        assertEquals(127, report[5].toInt())
        assertEquals(-127, report[6].toInt())
    }

    @Test
    fun keyboardReport_enforcesSixKeyRollover() {
        val report = HidReportEncoder.encodeKeyboardReport(
            modifiers = ModifierKey.LEFT_CTRL.bitMask or ModifierKey.LEFT_SHIFT.bitMask,
            keyCodes = listOf(HidKeys.A, HidKeys.B, HidKeys.C, HidKeys.D, HidKeys.E, HidKeys.F, HidKeys.G)
        )
        assertArrayEquals(
            byteArrayOf(
                0x03, 0x00,
                HidKeys.A.toByte(), HidKeys.B.toByte(), HidKeys.C.toByte(),
                HidKeys.D.toByte(), HidKeys.E.toByte(), HidKeys.F.toByte()
            ),
            report
        )
    }

    @Test
    fun consumerReport_encodesLittleEndian16BitUsage() {
        val report = HidReportEncoder.encodeConsumerReport(ConsumerUsages.MISSION_CONTROL) // 0x029F
        assertEquals(HidDescriptors.CONSUMER_REPORT_SIZE, report.size)
        assertEquals(0x9F, report[0].toInt() and 0xFF)
        assertEquals(0x02, report[1].toInt() and 0xFF)
    }

    @Test
    fun charToHidKey_mapsLowerUpperAndSymbols() {
        assertEquals(0 to HidKeys.A, HidReportEncoder.charToHidKey('a'))
        assertEquals(ModifierKey.LEFT_SHIFT.bitMask to HidKeys.Z, HidReportEncoder.charToHidKey('Z'))
        assertEquals(ModifierKey.LEFT_SHIFT.bitMask to HidKeys.NUM_1, HidReportEncoder.charToHidKey('!'))
        assertEquals(0 to HidKeys.ENTER, HidReportEncoder.charToHidKey('\n'))
        assertNull(HidReportEncoder.charToHidKey('€'))
    }
}
