package com.uncanny.polygamouse.data.bluetooth

/**
 * Composite USB/Bluetooth HID report descriptor supporting:
 *  - Report ID 1: High-precision 5-button Mouse (16-bit signed relative X/Y, 8-bit wheel, 8-bit AC Pan)
 *  - Report ID 2: Standard 6KRO Keyboard (8 modifier bits, 1 reserved byte, 6 key usages, LED output)
 *  - Report ID 3: Consumer Control (16-bit usage for media, volume, brightness, Spotlight/Search)
 */
object HidDescriptors {

    const val REPORT_ID_MOUSE: Int = 1
    const val REPORT_ID_KEYBOARD: Int = 2
    const val REPORT_ID_CONSUMER: Int = 3

    const val MOUSE_REPORT_SIZE: Int = 7
    const val KEYBOARD_REPORT_SIZE: Int = 8
    const val CONSUMER_REPORT_SIZE: Int = 2

    val COMPOSITE_DESCRIPTOR: ByteArray = byteArrayOf(
        // ============================================================
        // Report ID 1: Mouse (5 buttons, 16-bit X/Y, Wheel, AC Pan)
        // ============================================================
        0x05.toByte(), 0x01.toByte(), // Usage Page (Generic Desktop Ctrls)
        0x09.toByte(), 0x02.toByte(), // Usage (Mouse)
        0xA1.toByte(), 0x01.toByte(), // Collection (Application)
        0x85.toByte(), REPORT_ID_MOUSE.toByte(), // Report ID (1)
        0x09.toByte(), 0x01.toByte(), //   Usage (Pointer)
        0xA1.toByte(), 0x00.toByte(), //   Collection (Physical)
        // 5 Mouse Buttons
        0x05.toByte(), 0x09.toByte(), //     Usage Page (Button)
        0x19.toByte(), 0x01.toByte(), //     Usage Minimum (0x01)
        0x29.toByte(), 0x05.toByte(), //     Usage Maximum (0x05)
        0x15.toByte(), 0x00.toByte(), //     Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(), //     Logical Maximum (1)
        0x95.toByte(), 0x05.toByte(), //     Report Count (5)
        0x75.toByte(), 0x01.toByte(), //     Report Size (1)
        0x81.toByte(), 0x02.toByte(), //     Input (Data,Var,Abs)
        // 3 Padding Bits
        0x95.toByte(), 0x01.toByte(), //     Report Count (1)
        0x75.toByte(), 0x03.toByte(), //     Report Size (3)
        0x81.toByte(), 0x01.toByte(), //     Input (Const,Array,Abs)
        // 16-bit Relative X / Y
        0x05.toByte(), 0x01.toByte(), //     Usage Page (Generic Desktop Ctrls)
        0x09.toByte(), 0x30.toByte(), //     Usage (X)
        0x09.toByte(), 0x31.toByte(), //     Usage (Y)
        0x16.toByte(), 0x01.toByte(), 0x80.toByte(), // Logical Minimum (-32767)
        0x26.toByte(), 0xFF.toByte(), 0x7F.toByte(), // Logical Maximum (32767)
        0x75.toByte(), 0x10.toByte(), //     Report Size (16)
        0x95.toByte(), 0x02.toByte(), //     Report Count (2)
        0x81.toByte(), 0x06.toByte(), //     Input (Data,Var,Rel)
        // 8-bit Vertical Scroll Wheel
        0x09.toByte(), 0x38.toByte(), //     Usage (Wheel)
        0x15.toByte(), 0x81.toByte(), //     Logical Minimum (-127)
        0x25.toByte(), 0x7F.toByte(), //     Logical Maximum (127)
        0x75.toByte(), 0x08.toByte(), //     Report Size (8)
        0x95.toByte(), 0x01.toByte(), //     Report Count (1)
        0x81.toByte(), 0x06.toByte(), //     Input (Data,Var,Rel)
        // 8-bit Horizontal Scroll (AC Pan)
        0x05.toByte(), 0x0C.toByte(), //     Usage Page (Consumer)
        0x0A.toByte(), 0x38.toByte(), 0x02.toByte(), // Usage (AC Pan)
        0x15.toByte(), 0x81.toByte(), //     Logical Minimum (-127)
        0x25.toByte(), 0x7F.toByte(), //     Logical Maximum (127)
        0x75.toByte(), 0x08.toByte(), //     Report Size (8)
        0x95.toByte(), 0x01.toByte(), //     Report Count (1)
        0x81.toByte(), 0x06.toByte(), //     Input (Data,Var,Rel)
        0xC0.toByte(),                //   End Collection (Physical)
        0xC0.toByte(),                // End Collection (Application)

        // ============================================================
        // Report ID 2: Keyboard (Boot-compatible 6KRO + LED Output)
        // ============================================================
        0x05.toByte(), 0x01.toByte(), // Usage Page (Generic Desktop Ctrls)
        0x09.toByte(), 0x06.toByte(), // Usage (Keyboard)
        0xA1.toByte(), 0x01.toByte(), // Collection (Application)
        0x85.toByte(), REPORT_ID_KEYBOARD.toByte(), // Report ID (2)
        // Modifier Byte
        0x05.toByte(), 0x07.toByte(), //   Usage Page (Kbrd/Keypad)
        0x19.toByte(), 0xE0.toByte(), //   Usage Minimum (0xE0 - Left Control)
        0x29.toByte(), 0xE7.toByte(), //   Usage Maximum (0xE7 - Right GUI)
        0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(), //   Logical Maximum (1)
        0x75.toByte(), 0x01.toByte(), //   Report Size (1)
        0x95.toByte(), 0x08.toByte(), //   Report Count (8)
        0x81.toByte(), 0x02.toByte(), //   Input (Data,Var,Abs)
        // Reserved Byte
        0x95.toByte(), 0x01.toByte(), //   Report Count (1)
        0x75.toByte(), 0x08.toByte(), //   Report Size (8)
        0x81.toByte(), 0x01.toByte(), //   Input (Const,Array,Abs)
        // LED Output Report (5 bits + 3 bits padding)
        0x95.toByte(), 0x05.toByte(), //   Report Count (5)
        0x75.toByte(), 0x01.toByte(), //   Report Size (1)
        0x05.toByte(), 0x08.toByte(), //   Usage Page (LEDs)
        0x19.toByte(), 0x01.toByte(), //   Usage Minimum (Num Lock)
        0x29.toByte(), 0x05.toByte(), //   Usage Maximum (Kana)
        0x91.toByte(), 0x02.toByte(), //   Output (Data,Var,Abs)
        0x95.toByte(), 0x01.toByte(), //   Report Count (1)
        0x75.toByte(), 0x03.toByte(), //   Report Size (3)
        0x91.toByte(), 0x01.toByte(), //   Output (Const,Array,Abs)
        // 6-Key Rollover Array
        0x95.toByte(), 0x06.toByte(), //   Report Count (6)
        0x75.toByte(), 0x08.toByte(), //   Report Size (8)
        0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
        0x25.toByte(), 0x73.toByte(), //   Logical Maximum (115 - covers F13-F24)
        0x05.toByte(), 0x07.toByte(), //   Usage Page (Kbrd/Keypad)
        0x19.toByte(), 0x00.toByte(), //   Usage Minimum (0x00)
        0x29.toByte(), 0x73.toByte(), //   Usage Maximum (0x73)
        0x81.toByte(), 0x00.toByte(), //   Input (Data,Array,Abs)
        0xC0.toByte(),                // End Collection (Application)

        // ============================================================
        // Report ID 3: Consumer Control (16-bit Media/System Usages)
        // ============================================================
        0x05.toByte(), 0x0C.toByte(), // Usage Page (Consumer)
        0x09.toByte(), 0x01.toByte(), // Usage (Consumer Control)
        0xA1.toByte(), 0x01.toByte(), // Collection (Application)
        0x85.toByte(), REPORT_ID_CONSUMER.toByte(), // Report ID (3)
        0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
        0x26.toByte(), 0xFF.toByte(), 0x03.toByte(), // Logical Maximum (0x03FF)
        0x19.toByte(), 0x00.toByte(), //   Usage Minimum (0x00)
        0x2A.toByte(), 0xFF.toByte(), 0x03.toByte(), // Usage Maximum (0x03FF)
        0x75.toByte(), 0x10.toByte(), //   Report Size (16)
        0x95.toByte(), 0x01.toByte(), //   Report Count (1)
        0x81.toByte(), 0x00.toByte(), //   Input (Data,Array,Abs)
        0xC0.toByte()                 // End Collection (Application)
    )
}
