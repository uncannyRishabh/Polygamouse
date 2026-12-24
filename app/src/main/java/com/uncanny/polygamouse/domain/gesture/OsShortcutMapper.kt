package com.uncanny.polygamouse.domain.gesture

import com.uncanny.polygamouse.data.bluetooth.ConsumerUsages
import com.uncanny.polygamouse.data.bluetooth.HidKeys
import com.uncanny.polygamouse.domain.model.GestureAction
import com.uncanny.polygamouse.domain.model.HidAction
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.ModifierKey

/**
 * Pure Kotlin mapper translating high-level [GestureAction]s into native OS
 * keyboard chords, mouse events, or consumer control usages.
 */
object OsShortcutMapper {

    fun map(action: GestureAction, os: HostOs): HidAction {
        val effectiveOs = os.effectiveOs
        val ctrl = ModifierKey.LEFT_CTRL.bitMask
        val alt = ModifierKey.LEFT_ALT.bitMask
        val gui = ModifierKey.LEFT_GUI.bitMask

        return when (action) {
            GestureAction.NONE -> HidAction.None

            GestureAction.MISSION_CONTROL -> when (effectiveOs) {
                HostOs.MACOS, HostOs.IPADOS -> HidAction.KeyChord(ctrl, listOf(HidKeys.UP_ARROW))
                HostOs.IOS -> HidAction.KeyChord(gui, listOf(HidKeys.TAB))
                HostOs.WINDOWS -> HidAction.KeyChord(gui, listOf(HidKeys.TAB))
                HostOs.LINUX -> HidAction.KeyChord(gui, emptyList())
                HostOs.ANDROID -> HidAction.KeyChord(alt, listOf(HidKeys.TAB))
                HostOs.UNKNOWN -> HidAction.KeyChord(ctrl, listOf(HidKeys.UP_ARROW))
            }

            GestureAction.APP_EXPOSE -> when (effectiveOs) {
                HostOs.MACOS, HostOs.IPADOS -> HidAction.KeyChord(ctrl, listOf(HidKeys.DOWN_ARROW))
                HostOs.IOS -> HidAction.KeyChord(gui, listOf(HidKeys.H))
                HostOs.WINDOWS -> HidAction.KeyChord(gui, listOf(HidKeys.DOWN_ARROW))
                HostOs.LINUX -> HidAction.KeyChord(ctrl or alt, listOf(HidKeys.DOWN_ARROW))
                HostOs.ANDROID -> HidAction.KeyChord(alt or ModifierKey.LEFT_SHIFT.bitMask, listOf(HidKeys.TAB))
                HostOs.UNKNOWN -> HidAction.KeyChord(ctrl, listOf(HidKeys.DOWN_ARROW))
            }

            GestureAction.SPACE_LEFT -> when (effectiveOs) {
                HostOs.MACOS, HostOs.IPADOS, HostOs.IOS -> HidAction.KeyChord(ctrl, listOf(HidKeys.LEFT_ARROW))
                HostOs.WINDOWS -> HidAction.KeyChord(ctrl or gui, listOf(HidKeys.LEFT_ARROW))
                HostOs.LINUX -> HidAction.KeyChord(ctrl or alt, listOf(HidKeys.LEFT_ARROW))
                HostOs.ANDROID -> HidAction.KeyChord(ctrl or alt, listOf(HidKeys.LEFT_ARROW))
                HostOs.UNKNOWN -> HidAction.KeyChord(ctrl, listOf(HidKeys.LEFT_ARROW))
            }

            GestureAction.SPACE_RIGHT -> when (effectiveOs) {
                HostOs.MACOS, HostOs.IPADOS, HostOs.IOS -> HidAction.KeyChord(ctrl, listOf(HidKeys.RIGHT_ARROW))
                HostOs.WINDOWS -> HidAction.KeyChord(ctrl or gui, listOf(HidKeys.RIGHT_ARROW))
                HostOs.LINUX -> HidAction.KeyChord(ctrl or alt, listOf(HidKeys.RIGHT_ARROW))
                HostOs.ANDROID -> HidAction.KeyChord(ctrl or alt, listOf(HidKeys.RIGHT_ARROW))
                HostOs.UNKNOWN -> HidAction.KeyChord(ctrl, listOf(HidKeys.RIGHT_ARROW))
            }

            GestureAction.SHOW_DESKTOP -> when (effectiveOs) {
                HostOs.MACOS -> HidAction.KeyChord(0, listOf(HidKeys.F11))
                HostOs.IPADOS, HostOs.IOS -> HidAction.KeyChord(gui, listOf(HidKeys.H))
                HostOs.WINDOWS, HostOs.LINUX -> HidAction.KeyChord(gui, listOf(HidKeys.D))
                HostOs.ANDROID -> HidAction.ConsumerUsage(ConsumerUsages.AC_HOME)
                HostOs.UNKNOWN -> HidAction.KeyChord(0, listOf(HidKeys.F11))
            }

            GestureAction.LAUNCHPAD -> when (effectiveOs) {
                HostOs.MACOS -> HidAction.ConsumerUsage(ConsumerUsages.MISSION_CONTROL)
                HostOs.IPADOS, HostOs.IOS -> HidAction.KeyChord(gui, listOf(HidKeys.H))
                HostOs.WINDOWS -> HidAction.KeyChord(gui, emptyList())
                HostOs.LINUX -> HidAction.KeyChord(gui, listOf(HidKeys.A))
                HostOs.ANDROID -> HidAction.ConsumerUsage(ConsumerUsages.AC_HOME)
                HostOs.UNKNOWN -> HidAction.ConsumerUsage(ConsumerUsages.MISSION_CONTROL)
            }

            GestureAction.SMART_ZOOM -> when {
                effectiveOs.isApple -> HidAction.KeyChord(gui, listOf(HidKeys.NUM_0))
                else -> HidAction.KeyChord(ctrl, listOf(HidKeys.NUM_0))
            }

            GestureAction.ZOOM_IN -> when {
                effectiveOs.isApple -> HidAction.KeyChord(gui, listOf(HidKeys.EQUAL))
                else -> HidAction.KeyChord(ctrl, listOf(HidKeys.EQUAL))
            }

            GestureAction.ZOOM_OUT -> when {
                effectiveOs.isApple -> HidAction.KeyChord(gui, listOf(HidKeys.MINUS))
                else -> HidAction.KeyChord(ctrl, listOf(HidKeys.MINUS))
            }

            GestureAction.SPOTLIGHT -> when (effectiveOs) {
                HostOs.MACOS, HostOs.IPADOS, HostOs.IOS -> HidAction.KeyChord(gui, listOf(HidKeys.SPACE))
                HostOs.WINDOWS -> HidAction.KeyChord(gui, listOf(HidKeys.S))
                HostOs.LINUX -> HidAction.KeyChord(gui, emptyList())
                HostOs.ANDROID -> HidAction.ConsumerUsage(ConsumerUsages.AC_SEARCH)
                HostOs.UNKNOWN -> HidAction.KeyChord(gui, listOf(HidKeys.SPACE))
            }

            GestureAction.LOCK_SCREEN -> when {
                effectiveOs.isApple -> HidAction.KeyChord(ctrl or gui, listOf(HidKeys.Q))
                else -> HidAction.KeyChord(gui, listOf(HidKeys.L))
            }

            GestureAction.BACK -> when {
                effectiveOs.isApple -> HidAction.KeyChord(gui, listOf(HidKeys.LEFT_BRACKET))
                effectiveOs == HostOs.ANDROID -> HidAction.ConsumerUsage(ConsumerUsages.AC_BACK)
                else -> HidAction.KeyChord(alt, listOf(HidKeys.LEFT_ARROW))
            }

            GestureAction.FORWARD -> when {
                effectiveOs.isApple -> HidAction.KeyChord(gui, listOf(HidKeys.RIGHT_BRACKET))
                effectiveOs == HostOs.ANDROID -> HidAction.ConsumerUsage(ConsumerUsages.AC_FORWARD)
                else -> HidAction.KeyChord(alt, listOf(HidKeys.RIGHT_ARROW))
            }

            GestureAction.PLAY_PAUSE -> HidAction.ConsumerUsage(ConsumerUsages.PLAY_PAUSE)
        }
    }
}
