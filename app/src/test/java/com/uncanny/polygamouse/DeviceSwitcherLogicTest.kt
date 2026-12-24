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

    @Test
    fun recentHostsForPill_filtersToWindowAlwaysKeepsConnectedAndOrdersStably() {
        val now = 2_000_000_000_000L
        val fiveMinAgo = now - 5 * 60 * 1000L
        val twelveMinAgo = now - 12 * 60 * 1000L
        val thirtyMinAgo = now - 30 * 60 * 1000L

        val saved = listOf(
            HostDevice(address = "AA:01", name = "Old Windows", lastConnectedEpochMs = thirtyMinAgo),
            HostDevice(address = "BB:02", name = "Redmi", alias = "Phone", lastConnectedEpochMs = fiveMinAgo),
            HostDevice(address = "CC:03", name = "MacBook Pro", lastConnectedEpochMs = twelveMinAgo),
            HostDevice(address = "DD:04", name = "iPad", lastConnectedEpochMs = thirtyMinAgo)
        )
        // Even if iPad has a stale timestamp, if it is currently connected it stays in the pill
        val connected = listOf(HostDevice(address = "DD:04", name = "iPad"))

        val pill = com.uncanny.polygamouse.domain.model.recentHostsForPill(
            savedHosts = saved,
            connectedDevices = connected,
            activeTargetAddress = "DD:04",
            nowEpochMs = now
        )

        // Excludes Old Windows (30m ago, disconnected); keeps iPad (connected), MacBook Pro (12m), Phone/Redmi (5m)
        assertEquals(listOf("iPad", "MacBook Pro", "Phone"), pill.map { it.displayName })
        // Preserves saved alias from savedHosts over raw live name
        assertEquals("Phone", pill.first { it.address == "BB:02" }.displayName)
    }

    @Test
    fun recentHostsForPill_includesNewlyConnectedHostEvenIfClockIsBehind() {
        val staleClock = 2_000_000_000_000L
        val justConnected = staleClock + 18_000L // 18s ahead of last 30s clock tick
        val twoMinAgo = staleClock - 2 * 60 * 1000L

        val saved = listOf(
            HostDevice(address = "AA:01", name = "MacBook Pro", lastConnectedEpochMs = twoMinAgo),
            HostDevice(address = "BB:02", name = "Redmi", lastConnectedEpochMs = justConnected)
        )

        val pill = com.uncanny.polygamouse.domain.model.recentHostsForPill(
            savedHosts = saved,
            connectedDevices = emptyList(),
            activeTargetAddress = null,
            nowEpochMs = staleClock
        )

        assertEquals(listOf("MacBook Pro", "Redmi"), pill.map { it.displayName })
    }

    @Test
    fun truncateDeviceName_capsLongNamesWithEllipsisAndTrimsWhitespace() {
        assertEquals("MacBook Pro", com.uncanny.polygamouse.domain.model.truncateDeviceName("MacBook Pro", 20))
        assertEquals("12345678901234567890", com.uncanny.polygamouse.domain.model.truncateDeviceName("12345678901234567890", 20))
        assertEquals("1234567890123456789…", com.uncanny.polygamouse.domain.model.truncateDeviceName("123456789012345678901", 20))
        assertEquals("Living Room MacBook…", com.uncanny.polygamouse.domain.model.truncateDeviceName("Living Room MacBook Pro Max Ultra", 20))
        assertEquals("Short Name", com.uncanny.polygamouse.domain.model.truncateDeviceName("  Short Name  ", 20))
    }

    @Test
    fun appPreferences_defaultsToAirMouseMode() {
        val prefs = com.uncanny.polygamouse.domain.model.AppPreferences()
        assertEquals(
            com.uncanny.polygamouse.domain.model.MouseTrackingMode.AIR,
            prefs.mouseTrackingMode
        )
    }
}
