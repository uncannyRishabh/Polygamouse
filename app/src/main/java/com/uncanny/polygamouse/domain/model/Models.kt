package com.uncanny.polygamouse.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class InputMode(val label: String) {
    MOUSE("Mouse"),
    TRACKPAD("Trackpad"),
    COMBO("Combo")
}

@Serializable
enum class MouseTrackingMode(val label: String) {
    SURFACE("Surface"),
    AIR("Air")
}

@Serializable
enum class SurfaceProfile(val label: String) {
    ADAPTIVE("Adaptive"),
    DESK("Flat Desk")
}

@Serializable
enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class SurfaceCalibrationState {
    NO_SENSORS,
    UNCALIBRATED,
    CALIBRATING,
    HOLD_STILL,
    CALIBRATED,
    LIFTED,
    TILT_DRIFTED,
    SURFACE_TOO_STEEP
}

@Serializable
enum class HostOs(val label: String, val defaultNaturalScroll: Boolean) {
    MACOS("macOS", true),
    WINDOWS("Windows", false),
    LINUX("Linux", false),
    IPADOS("iPadOS", true),
    IOS("iOS", true),
    ANDROID("Android", false),
    UNKNOWN("Auto", true);

    val effectiveOs: HostOs
        get() = if (this == UNKNOWN) MACOS else this

    val isApple: Boolean
        get() = this == MACOS || this == IPADOS || this == IOS
}

@Serializable
enum class DeviceCategory(val label: String) {
    LAPTOP("Laptop"),
    DESKTOP("Desktop"),
    TABLET("Tablet"),
    TV("TV"),
    PHONE("Phone")
}

@Serializable
enum class HapticIntensity(val label: String, val scale: Float) {
    OFF("Off", 0f),
    LIGHT("Light", 0.45f),
    MEDIUM("Medium", 0.72f),
    FIRM("Firm", 1.0f)
}

@Serializable
enum class GestureAction(val label: String) {
    NONE("None"),
    MISSION_CONTROL("Mission Control / Task View"),
    APP_EXPOSE("App Exposé / Minimize"),
    SPACE_LEFT("Previous Desktop"),
    SPACE_RIGHT("Next Desktop"),
    SHOW_DESKTOP("Show Desktop"),
    LAUNCHPAD("Launchpad / App Launcher"),
    SMART_ZOOM("Smart Zoom"),
    ZOOM_IN("Zoom In"),
    ZOOM_OUT("Zoom Out"),
    SPOTLIGHT("Search / Spotlight"),
    LOCK_SCREEN("Lock Screen"),
    BACK("Navigate Back"),
    FORWARD("Navigate Forward"),
    PLAY_PAUSE("Play / Pause")
}

@Serializable
data class TrackpadGestureConfig(
    val threeFingerDrag: Boolean = false,
    val threeFingerUp: GestureAction = GestureAction.MISSION_CONTROL,
    val threeFingerDown: GestureAction = GestureAction.APP_EXPOSE,
    val threeFingerLeft: GestureAction = GestureAction.SPACE_LEFT,
    val threeFingerRight: GestureAction = GestureAction.SPACE_RIGHT,
    val fourFingerUp: GestureAction = GestureAction.MISSION_CONTROL,
    val fourFingerDown: GestureAction = GestureAction.APP_EXPOSE,
    val fourFingerLeft: GestureAction = GestureAction.SPACE_LEFT,
    val fourFingerRight: GestureAction = GestureAction.SPACE_RIGHT,
    val fourFingerPinchIn: GestureAction = GestureAction.LAUNCHPAD,
    val fourFingerSpread: GestureAction = GestureAction.SHOW_DESKTOP,
    val fiveFingerPinchIn: GestureAction = GestureAction.LAUNCHPAD,
    val fiveFingerSpread: GestureAction = GestureAction.SHOW_DESKTOP
)

@Serializable
data class HostDevice(
    val address: String,
    val name: String,
    val alias: String? = null,
    val category: DeviceCategory = DeviceCategory.LAPTOP,
    val detectedOs: HostOs = HostOs.UNKNOWN,
    val osOverride: HostOs? = null,
    val mouseDpi: Int = 1200,
    val mouseAcceleration: Boolean = true,
    val trackpadSpeed: Float = 1.0f,
    val naturalScrollOverride: Boolean? = null,
    val lastConnectedEpochMs: Long = 0L
) {
    val displayName: String
        get() = alias?.takeIf { it.isNotBlank() } ?: name.ifBlank { address }

    val activeOs: HostOs
        get() = (osOverride ?: detectedOs).effectiveOs

    val isNaturalScroll: Boolean
        get() = naturalScrollOverride ?: activeOs.defaultNaturalScroll

    val isNamed: Boolean
        get() = name.isNotBlank() && !name.equals(address, ignoreCase = true)
}

/** Default recency window for quick-switching hosts from the home-screen top pill. */
const val RECENT_HOST_WINDOW_MS: Long = 15L * 60L * 1000L

/**
 * Pure wrap-around index helper for cycling through hosts in the top pill.
 * Returns -1 when [count] <= 0.
 */
fun cycleDeviceIndex(currentIndex: Int, count: Int, step: Int): Int {
    if (count <= 0) return -1
    val safeCurrent = if (currentIndex in 0 until count) currentIndex else 0
    return ((safeCurrent + step) % count + count) % count
}

/**
 * Builds the compact list of hosts shown in the swipeable top pill:
 *  - Always includes any currently connected host (or [activeTargetAddress] if found).
 *  - Includes saved hosts connected within [windowMs] (default: last 15 minutes).
 *  - Excludes older saved hosts so the pill stays focused.
 *  - Sorted deterministically by displayName + address so dot positions never jump when switching.
 */
fun recentHostsForPill(
    savedHosts: List<HostDevice>,
    connectedDevices: List<HostDevice>,
    activeTargetAddress: String?,
    nowEpochMs: Long,
    windowMs: Long = RECENT_HOST_WINDOW_MS
): List<HostDevice> {
    val savedByAddr = savedHosts.associateBy { it.address }
    val selected = LinkedHashMap<String, HostDevice>()

    // Always include live connected hosts (prefer saved alias / OS overrides)
    for (live in connectedDevices) {
        selected[live.address] = savedByAddr[live.address] ?: live
    }

    // Include recently connected saved hosts within the rolling window
    for (saved in savedHosts) {
        val last = saved.lastConnectedEpochMs
        val isRecent = last > 0L && (nowEpochMs - last) <= windowMs
        val isActive = saved.address == activeTargetAddress
        if ((isRecent || isActive) && saved.address !in selected) {
            selected[saved.address] = saved
        }
    }

    return selected.values.sortedWith(
        compareBy<HostDevice> { it.displayName.lowercase() }.thenBy { it.address }
    )
}

/**
 * Truncates long Bluetooth device names cleanly with an ellipsis so pill OS badges
 * and right-side switcher indicators always keep reserved space.
 */
fun truncateDeviceName(name: String, maxChars: Int = 20): String {
    val trimmed = name.trim()
    if (maxChars <= 1 || trimmed.length <= maxChars) return trimmed
    return trimmed.take(maxChars - 1).trimEnd() + "…"
}

sealed interface ConnectionState {
    data object BluetoothDisabled : ConnectionState
    data object PermissionRequired : ConnectionState
    data object Unregistered : ConnectionState
    data object Registering : ConnectionState
    data object Ready : ConnectionState
    data object Discoverable : ConnectionState
    data class Connecting(val deviceName: String, val address: String) : ConnectionState
    data class Connected(val deviceName: String, val address: String) : ConnectionState
    data class Disconnecting(val deviceName: String, val address: String) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

enum class ModifierKey(val bitMask: Int, val macLabel: String, val pcLabel: String) {
    LEFT_CTRL(0x01, "⌃", "Ctrl"),
    LEFT_SHIFT(0x02, "⇧", "Shift"),
    LEFT_ALT(0x04, "⌥", "Alt"),
    LEFT_GUI(0x08, "⌘", "Win"),
    RIGHT_CTRL(0x10, "⌃", "Ctrl"),
    RIGHT_SHIFT(0x20, "⇧", "Shift"),
    RIGHT_ALT(0x40, "⌥", "Alt"),
    RIGHT_GUI(0x80, "⌘", "Win");

    fun labelFor(os: HostOs): String = when {
        os.effectiveOs.isApple -> macLabel
        else -> pcLabel
    }
}

enum class ModifierLatch {
    OFF,
    LATCHED,
    LOCKED
}

data class ActiveModifiers(
    val states: Map<ModifierKey, ModifierLatch> = emptyMap()
) {
    fun stateOf(key: ModifierKey): ModifierLatch = states[key] ?: ModifierLatch.OFF

    fun bitMask(): Int {
        var mask = 0
        for ((key, state) in states) {
            if (state != ModifierLatch.OFF) {
                mask = mask or key.bitMask
            }
        }
        return mask
    }

    fun toggle(key: ModifierKey): ActiveModifiers {
        val next = when (stateOf(key)) {
            ModifierLatch.OFF -> ModifierLatch.LATCHED
            ModifierLatch.LATCHED -> ModifierLatch.LOCKED
            ModifierLatch.LOCKED -> ModifierLatch.OFF
        }
        val mutable = states.toMutableMap()
        if (next == ModifierLatch.OFF) {
            mutable.remove(key)
        } else {
            mutable[key] = next
        }
        return ActiveModifiers(mutable)
    }

    fun consumeLatched(): ActiveModifiers {
        val filtered = states.filterValues { it == ModifierLatch.LOCKED }
        return if (filtered.size == states.size) this else ActiveModifiers(filtered)
    }

    fun hasAny(): Boolean = states.isNotEmpty()
}

@Serializable
data class AppPreferences(
    val savedDevices: List<HostDevice> = emptyList(),
    val lastActiveAddress: String? = null,
    val lastInputMode: InputMode = InputMode.TRACKPAD,
    val hapticIntensity: HapticIntensity = HapticIntensity.MEDIUM,
    val gestureConfig: TrackpadGestureConfig = TrackpadGestureConfig(),
    val defaultMouseDpi: Int = 1200,
    val defaultMouseAcceleration: Boolean = true,
    val defaultTrackpadSpeed: Float = 1.0f,
    val comboFullscreenKeyboard: Boolean = false,
    val mouseTrackingMode: MouseTrackingMode = MouseTrackingMode.AIR,
    val surfaceProfile: SurfaceProfile = SurfaceProfile.ADAPTIVE,
    val mouseSmoothing: Float = 0.55f,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val showImuTraceButton: Boolean = false
)

sealed interface HidAction {
    data class KeyChord(
        val modifiers: Int = 0,
        val keys: List<Int> = emptyList()
    ) : HidAction

    data class ConsumerUsage(val usageId: Int) : HidAction

    data class MouseButtonClick(val buttonMask: Int) : HidAction

    data class MouseScroll(val wheelY: Int = 0, val panX: Int = 0) : HidAction

    data object None : HidAction
}

object MouseButtons {
    const val NONE = 0x00
    const val LEFT = 0x01
    const val RIGHT = 0x02
    const val MIDDLE = 0x04
    const val BACK = 0x08
    const val FORWARD = 0x10
}
