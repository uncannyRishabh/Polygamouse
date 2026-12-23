package com.uncanny.polygamouse

import com.uncanny.polygamouse.domain.model.HostDevice
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.cycleDeviceIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSwitcherLogicTest {

    @Test
    fun cycleDeviceIndex_handlesEmptyAndSingleDevice() {
        assertEquals(-1, cycleDeviceIndex(0, 0, 1))
        assertEquals(-1, cycleDeviceIndex(0, 0, -1))
        assertEquals(0, cycleDeviceIndex(0, 1, 1))
        assertEquals(0, cycleDeviceIndex(0, 1, -1))
    }

    @Test
    fun cycleDeviceIndex_wrapsForwardAndBackward() {
        assertEquals(1, cycleDeviceIndex(0, 3, 1))
        assertEquals(2, cycleDeviceIndex(1, 3, 1))
        assertEquals(0, cycleDeviceIndex(2, 3, 1))
        assertEquals(2, cycleDeviceIndex(0, 3, -1))
        assertEquals(1, cycleDeviceIndex(2, 3, -1))
        assertEquals(0, cycleDeviceIndex(1, 3, -1))
    }

    @Test
    fun cycleDeviceIndex_clampsOutOfBoundsCurrentIndex() {
        assertEquals(1, cycleDeviceIndex(-5, 4, 1))
        assertEquals(3, cycleDeviceIndex(99, 4, -1))
    }

    @Test
    fun hostDevice_isNamed_filtersBlankAndMacAddressNames() {
        val mac = "AA:BB:CC:DD:EE:FF"
        assertFalse(HostDevice(address = mac, name = "").isNamed)
        assertFalse(HostDevice(address = mac, name = "   ").isNamed)
        assertFalse(HostDevice(address = mac, name = mac).isNamed)
        assertFalse(HostDevice(address = mac, name = mac.lowercase()).isNamed)
        assertTrue(HostDevice(address = mac, name = "MacBook Pro").isNamed)
    }

    @Test
    fun savedHostFilter_excludesLegacyUnconnectedBondedDevices() {
        val mixed = listOf(
            HostDevice(
                address = "11:11:11:11:11:11",
                name = "Sony WH-1000XM5",
                lastConnectedEpochMs = 0L
            ),
            HostDevice(
                address = "22:22:22:22:22:22",
                name = "MacBook Pro",
                alias = "Work Mac",
                detectedOs = HostOs.MACOS,
                lastConnectedEpochMs = 1_700_000_000_000L
            ),
            HostDevice(
                address = "33:33:33:33:33:33",
                name = "ThinkPad X1",
                detectedOs = HostOs.WINDOWS,
                lastConnectedEpochMs = 1_700_000_050_000L
            )
        )
        val savedOnly = mixed.filter { it.lastConnectedEpochMs > 0L }
            .sortedByDescending { it.lastConnectedEpochMs }

        assertEquals(2, savedOnly.size)
        assertEquals("ThinkPad X1", savedOnly[0].displayName)
        assertEquals("Work Mac", savedOnly[1].displayName)
    }
}
