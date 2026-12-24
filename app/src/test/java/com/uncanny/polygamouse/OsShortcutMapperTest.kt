package com.uncanny.polygamouse

import com.uncanny.polygamouse.data.bluetooth.HidKeys
import com.uncanny.polygamouse.domain.gesture.OsShortcutMapper
import com.uncanny.polygamouse.domain.model.GestureAction
import com.uncanny.polygamouse.domain.model.HidAction
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.ModifierKey
import org.junit.Assert.assertEquals
import org.junit.Test

class OsShortcutMapperTest {

    @Test
    fun missionControl_mapsPerOs() {
        val mac = OsShortcutMapper.map(GestureAction.MISSION_CONTROL, HostOs.MACOS) as HidAction.KeyChord
        assertEquals(ModifierKey.LEFT_CTRL.bitMask, mac.modifiers)
        assertEquals(listOf(HidKeys.UP_ARROW), mac.keys)

        val win = OsShortcutMapper.map(GestureAction.MISSION_CONTROL, HostOs.WINDOWS) as HidAction.KeyChord
        assertEquals(ModifierKey.LEFT_GUI.bitMask, win.modifiers)
        assertEquals(listOf(HidKeys.TAB), win.keys)
    }

    @Test
    fun showDesktop_mapsPerOs() {
        val mac = OsShortcutMapper.map(GestureAction.SHOW_DESKTOP, HostOs.MACOS) as HidAction.KeyChord
        assertEquals(listOf(HidKeys.F11), mac.keys)

        val win = OsShortcutMapper.map(GestureAction.SHOW_DESKTOP, HostOs.WINDOWS) as HidAction.KeyChord
        assertEquals(ModifierKey.LEFT_GUI.bitMask, win.modifiers)
        assertEquals(listOf(HidKeys.D), win.keys)

        val linux = OsShortcutMapper.map(GestureAction.SHOW_DESKTOP, HostOs.LINUX) as HidAction.KeyChord
        assertEquals(ModifierKey.LEFT_GUI.bitMask, linux.modifiers)
        assertEquals(listOf(HidKeys.D), linux.keys)
    }

    @Test
    fun switchDesktops_mapsPerOs() {
        val mac = OsShortcutMapper.map(GestureAction.SPACE_RIGHT, HostOs.MACOS) as HidAction.KeyChord
        assertEquals(ModifierKey.LEFT_CTRL.bitMask, mac.modifiers)

        val win = OsShortcutMapper.map(GestureAction.SPACE_RIGHT, HostOs.WINDOWS) as HidAction.KeyChord
        assertEquals(ModifierKey.LEFT_CTRL.bitMask or ModifierKey.LEFT_GUI.bitMask, win.modifiers)

        val linux = OsShortcutMapper.map(GestureAction.SPACE_RIGHT, HostOs.LINUX) as HidAction.KeyChord
        assertEquals(ModifierKey.LEFT_CTRL.bitMask or ModifierKey.LEFT_ALT.bitMask, linux.modifiers)
    }

    @Test
    fun androidAndIos_mapNativeActions() {
        val androidHome = OsShortcutMapper.map(GestureAction.SHOW_DESKTOP, HostOs.ANDROID) as HidAction.ConsumerUsage
        assertEquals(com.uncanny.polygamouse.data.bluetooth.ConsumerUsages.AC_HOME, androidHome.usageId)

        val androidBack = OsShortcutMapper.map(GestureAction.BACK, HostOs.ANDROID) as HidAction.ConsumerUsage
        assertEquals(com.uncanny.polygamouse.data.bluetooth.ConsumerUsages.AC_BACK, androidBack.usageId)

        val iosHome = OsShortcutMapper.map(GestureAction.SHOW_DESKTOP, HostOs.IOS) as HidAction.KeyChord
        assertEquals(ModifierKey.LEFT_GUI.bitMask, iosHome.modifiers)
        assertEquals(listOf(HidKeys.H), iosHome.keys)

        val iosSwitcher = OsShortcutMapper.map(GestureAction.MISSION_CONTROL, HostOs.IOS) as HidAction.KeyChord
        assertEquals(ModifierKey.LEFT_GUI.bitMask, iosSwitcher.modifiers)
        assertEquals(listOf(HidKeys.TAB), iosSwitcher.keys)

        val iosSpotlight = OsShortcutMapper.map(GestureAction.SPOTLIGHT, HostOs.IOS) as HidAction.KeyChord
        assertEquals(ModifierKey.LEFT_GUI.bitMask, iosSpotlight.modifiers)
        assertEquals(listOf(HidKeys.SPACE), iosSpotlight.keys)
    }
}
