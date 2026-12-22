# Polygamouse — Android Agent Implementation Plan

> **Project**: `com.uncanny.polygamouse` (Clientless Bluetooth HID Mouse, Trackpad & Keyboard)
> **Current Baseline**: AGP `9.5.3`, `compileSdk = 37`, `targetSdk = 37`, `minSdk = 28` (Android 9+ required for `BluetoothHidDevice`)
> **Reference Inspiration**: [`ToxicOrca/ghostboard-android-bluetooth-mouse-keyboard`](https://github.com/ToxicOrca/ghostboard-android-bluetooth-mouse-keyboard.git) (Bluetooth HID combo descriptors, background report throttling, idle wake-up pulse, click-and-drag state preservation, split/fullscreen keyboard UX)
> **UI System**: Jetpack Compose + **Material 3 Expressive** (`androidx.compose.material3:material3:1.5.0+` stable)

---

## 1. Agent Setup & Official Android Skills Protocol

> **IDE / Toolchain Note**: This workspace is configured on **AGP 9.5.3 / SDK 37** (matching **Android Studio Rabbit 2 | 2026.2.2**, rather than the legacy Giraffe release). Use the latest official **Android Skills** (`github.com/android/skills`), supported natively in Android Studio Agent Mode (`@skill-name`) and Android CLI.

Before writing feature code, check installed skills and add the relevant official Android skills into the project root (`.skills/` or `.agent/skills/`):

```bash
android skills list
android skills add --all --project=.
```

### Mandatory Skill Invocation Matrix

Invoke the corresponding Android skill at every stage below to enforce current Android best practices:

| Phase / Task | Official Android Skill to Invoke | Why It Matters Here |
| :--- | :--- | :--- |
| Converting template from XML/Views to Compose | **Migrate to Compose** (`migrate-to-compose`) | Replaces starter AppCompat/XML setup with clean Compose entrypoints and BOM dependencies. |
| Full-screen canvas & IME keyboard insets | **Make app edge-to-edge** (`edge-to-edge`) | Ensures trackpad/mouse surfaces span edge-to-edge and uses `WindowInsetsRulers.Ime` so toggling the native Android IME causes zero jank or double padding. |
| Multi-screen flow & gesture-safe back handling | **Set up Navigation 3** & **Use the NavigationEvent library** (`navigation-event`) | Modern type-safe navigation and Predictive Back handling that safely coordinates with multi-finger trackpad edge swipes. |
| Portrait, landscape & foldable layouts | **Make app adaptive** (`adaptive`) | Adapts Trackpad + Keyboard combo split ratios and controls across phones, landscape mode, and foldables. |
| 120Hz touch, scroll wheel & sensor animations | **Optimize Compose performance** (`jetpack-compose-performance`) | Prevents dropped frames during rapid pointer/sensor input via draw-phase deferral (`graphicsLayer`, `drawWithCache`), `Modifier.Node`, and zero-recomposition hot paths. |
| Bluetooth & foreground service permissions | **Audit and fix permission security** (`permission-security`) | Hardens Android 12–17 Bluetooth permissions (`BLUETOOTH_CONNECT`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_SCAN`), foreground service types, and Intent safety. |
| Background HID IPC & sensor threading | **Audit and fix ANRs** (`anr-audit`) | Ensures `BluetoothHidDevice` calls, sensor listeners, and haptic dispatch never stall the main thread. |
| Unit, UI & screenshot verification | **Set up testing strategy** (`testing-setup`) | Scaffolds unit tests (HID byte encoders, gesture state machine, sensor fusion) and Compose UI/screenshot tests. |
| Release tuning & latency profiling | **Use Android profilers** (`android-profiler`) & **Audit R8 configuration** (`r8-analyzer`) | Profiles frame/input latency with Perfetto and verifies release R8 rules (`optimization.enable = true`). |
| Build, deploy & device verification | **Use Android CLI** (`android-cli`) | Compiles, installs, and inspects live behavior on connected physical Android devices. |

---

## 2. Core Functional Requirements

### 2.1 Clientless Bluetooth HID Engine
- **Zero Host Software**: Use Android's `BluetoothHidDevice` API (`minSdk = 28`) to register as a standard Bluetooth Human Interface Device. Must work natively out of the box on macOS, Windows, Linux, iPadOS, and Android hosts.
- **Composite HID Report Descriptor**: Register a single multi-report descriptor supporting:
  - **Report ID 1 — Mouse**: 5-button bitmask (Left, Right, Middle, Back, Forward), relative X/Y movement (16-bit signed preferred for high-DPI precision, with 8-bit compatibility fallback if needed), vertical wheel, and horizontal AC Pan wheel.
  - **Report ID 2 — Keyboard**: 8-bit modifier mask (`LCtrl`, `LShift`, `LAlt`, `LGui`, `RCtrl`, `RShift`, `RAlt`, `RGui`), reserved byte, and 6-key rollover (6KRO) USB HID usage array.
  - **Report ID 3 — Consumer Control**: Media playback, volume, brightness, and OS system triggers (e.g., AC Search / Spotlight, Mission Control / Task View helpers where supported).
- **Low-Latency Pipeline (GhostBoard-inspired)**:
  - Run HID report serialization and `sendReport()` on a dedicated single-threaded background dispatcher/executor with frame-rate-aligned coalescing (e.g., 60–125Hz mouse delta accumulation) to avoid Bluetooth buffer bloat and UI lag.
  - **Idle Wake-Up Pulse**: Send a zero-delta wake-up report after a short idle window to wake the Bluetooth link out of sniff mode before the next user input.
  - **Click-and-Drag Preservation**: Maintain active mouse button bitmask state across subsequent relative movement reports so dragging windows, sliders, and text selections works seamlessly.
  - **Foreground Service**: Keep the HID profile registered and connected reliably via a lightweight `connectedDevice` foreground service while the user toggles IMEs or switches apps briefly.

### 2.2 Input Mode 1 — Physical / Air Mouse Mode
Turns the phone itself into a physical/air mouse controlled by moving the device:
- **Motion Tracking**:
  - Primary input via **accelerometer + IMU sensor fusion** (`TYPE_LINEAR_ACCELERATION` + `TYPE_GYROSCOPE` / `TYPE_ROTATION_VECTOR` high-rate sampling `SENSOR_DELAY_GAME` or `SENSOR_DELAY_FASTEST`, with an accelerometer-only fallback for hardware without a gyroscope).
  - Implement drift suppression: high-pass/complementary filtering, zero-velocity update (ZUPT) dead-zone calibration when resting on a desk, and automatic bias calibration on mode entry.
  - Provide a **Clutch / Lift Pause** mechanism (e.g., hold-to-move toggle or quick pause/re-center control) so repositioning the phone on a desk or in mid-air does not move the cursor unintentionally.
- **Hardware-Style Controls**:
  - Dedicated **Left Click** and **Right Click** zones supporting press-hold-release (for dragging and context menus).
  - Dedicated **Scroll Wheel** zone supporting vertical scrolling (and optional horizontal tilt/swipe) with momentum and crisp detent haptics on each scroll notch.
- **DPI Setting**:
  - Real-time adjustable **DPI / sensitivity** control specific to Mouse Mode (e.g., 400–3200 DPI equivalent scale + optional pointer acceleration toggle), persisted per host device.

### 2.3 Input Mode 2 — Multi-Touch Trackpad Mode (macOS-Class)
Full-surface multi-touch trackpad supporting **1 through 5 simultaneous fingers** and macOS-equivalent gestures & haptics:
- **Gesture Matrix** (mapped dynamically to the active Host OS):
  - **1 Finger**: Smooth cursor movement with sub-pixel remainder accumulation and velocity-based acceleration; tap-to-click; double-tap; tap-and-drag; click-and-drag.
  - **2 Fingers**: Tap to right-click (secondary click); smooth vertical & horizontal scroll with inertial fling; pinch-to-zoom; two-finger double-tap (Smart Zoom).
  - **3 Fingers**: Optional three-finger drag; swipe up (Mission Control / Task View), swipe down (App Exposé / Minimize), swipe left/right (Switch Spaces / Virtual Desktops).
  - **4 Fingers**: Swipe left/right (Switch Spaces / Virtual Desktops), swipe up (Mission Control / Task View), swipe down (App Exposé), pinch in (Launchpad / App Launcher), spread out (Show Desktop).
  - **5 Fingers**: Pinch in (Launchpad / Start Menu), spread out (Show Desktop).
- **macOS Taptic-Style Haptic Feedback Engine**:
  - Build a dedicated `HapticEngine` leveraging `VibrationEffect.Composition` primitives (`PRIMITIVE_CLICK`, `PRIMITIVE_TICK`, `PRIMITIVE_LOW_TICK`, `PRIMITIVE_THUD`, `PRIMITIVE_QUICK_RISE`) on API 30+ with graceful fallback (`EFFECT_CLICK`, `EFFECT_HEAVY_CLICK`, `HapticFeedbackConstants`) on API 28–29.
  - Distinct haptic profiles for:
    - Press-down vs. release detent (simulating a mechanical/Force Touch click).
    - Secondary click (crisp double-subtle click or firmer click).
    - Scroll ticks (subtle low-tick micro-detents).
    - Multi-finger gesture commit (tactile confirmation when a 3/4/5-finger swipe crosses the activation threshold).
    - Drag lock / unlock feedback.
  - User-adjustable haptic intensity (Off / Light / Medium / Firm).

### 2.4 Input Mode 3 — Native Android IME Keyboard Mode
- **User's Own Keyboard**: Toggle the system Android IME (Gboard, SwiftKey, etc.) anytime from any mode via a persistent quick-toggle action.
- **IME-to-HID Bridge**:
  - Capture text commits, deletions, enter/done actions, and hardware key events via a Compose `BasicTextField` (`TextFieldState`) or custom `InputConnection` bridge without obstructing the workspace.
  - Translate committed characters (including shifted symbols and punctuation) into accurate USB HID keyboard scancodes + modifier masks in real time, and support Backspace repeat on hold.

### 2.5 Input Mode 4 — Trackpad + Full Hardware Keyboard Combo Mode
Inspired by GhostBoard's split view, upgraded to emulate a full desktop keyboard alongside the trackpad:
- **Split & Fullscreen Toggle**:
  - Default split workspace: upper multi-touch trackpad surface + lower hardware-emulated keyboard, with a one-tap toggle to expand the keyboard fullscreen or switch to the user's native Android IME anytime.
- **Full Hardware Key Emulation**:
  - Complete key set: `Esc`, **`F1–F12` function row**, `Fn` toggle (switches between `F1–F12` and media/system consumer keys), number row, QWERTY, symbols, `Tab`, `Caps Lock`, `Backspace`, `Enter`, `Delete`, `Insert`, `Home`, `End`, `Page Up`, `Page Down`, and full **Arrow Key** cluster.
  - **Sticky & Latched Modifiers**: Single tap latches a modifier (`Shift`, `Ctrl`, `Alt/Option`, `Cmd/Win`) for the next key press; double-tap locks it; tapping `Cmd`/`Win` alone triggers Spotlight/Start Menu; holding supports chorded shortcuts (`Cmd+Shift+4`, `Ctrl+Alt+Del`, etc.).

### 2.6 Host OS Detection & Adaptive Key Mapping
- **Automatic Host OS Detection**:
  - Inspect Bluetooth SDP / PnP Device ID (Vendor ID heuristics: e.g., Apple `0x004C`/`0x05AC` → macOS, Microsoft `0x0006`/`0x045E` → Windows), Bluetooth Class of Device, and device name heuristics upon connection.
  - **Manual Per-Device Override**: Because Bluetooth HID hosts do not always expose a guaranteed OS fingerprint, allow instant 1-tap OS override (**macOS** / **Windows** / **Linux**) persisted per paired device.
- **OS-Aware Behavior**:
  - Dynamically swap modifier labels and positions on the emulated keyboard (`Control / Option / Command` for macOS vs. `Ctrl / Win / Alt` for Windows).
  - Translate multi-finger trackpad gestures into the exact native OS shortcut chords (e.g., macOS `Ctrl+Up/Down/Left/Right`, `Cmd+Plus/Minus`, `F11` vs. Windows `Win+Tab`, `Ctrl+Win+Left/Right`, `Win+D`, `Ctrl+Plus/Minus`).
  - Apply sensible per-OS defaults for natural vs. classic scroll direction.

### 2.7 Multi-Device Connectivity & Switcher
- **Multi-Host Management**:
  - Maintain a persistent list of paired/saved host devices (stored in DataStore / Room) with: MAC address, custom alias, icon/category (Laptop, Desktop, Tablet, TV), detected/overridden Host OS, connection status, and per-device tuning (Mouse DPI, Trackpad speed, scroll direction).
  - Support **Add / Pair New Device** flow (discoverable mode + guided Bluetooth pairing state) and **Quick Switching** between saved hosts (cleanly disconnecting the active HID host and connecting to the target host with live connection status transitions and auto-reconnect).

---

## 3. Material 3 Expressive Direction & High-Level UI Skeleton

> **Design Philosophy**: Follow **Material 3 Expressive** (`androidx.compose.material3:material3:1.5.0+` stable) using dynamic color, rich tonal surface hierarchy, expressive `MotionScheme` spring physics, shape-morphing active states, and variable-font typography. **Do not lock down rigid visual styling, hex codes, or exact pixel specs**—treat the layout below as a functional skeleton for the agent to craft idiomatically with Material 3 Expressive components.

### 3.1 Material 3 Expressive Component Mapping
- **Theming & Motion**: `MaterialExpressiveTheme` / `MaterialTheme` with dynamic color support, `MotionScheme.expressive()` spring animations, and expressive shape tokens (`Shapes` with shape-morphing transitions between idle and active states).
- **Controls**:
  - Expressive **`ButtonGroup`** (connected toggle buttons) for mode switching and OS profile selection.
  - **`FloatingToolbar`** or compact expressive top/bottom control bar for quick IME toggle, fullscreen keyboard toggle, and settings access.
  - **`SplitButton`** / expressive pill trigger for the active device indicator & switcher.
  - **`LoadingIndicator`** / **`LinearWavyProgressIndicator`** for Bluetooth pairing, connecting, and reconnecting states.
  - Expressive **`Slider`** for real-time Mouse DPI, trackpad sensitivity, and haptic intensity.

### 3.2 High-Level Structural Skeleton

```text
+-------------------------------------------------------+
|  [ Top Utility Strip ]                                |
|  ( Active Device Switcher Pill + OS Badge )  (Settings)|
+-------------------------------------------------------+
|                                                       |
|                                                       |
|              [ Primary Input Canvas ]                 |
|                                                       |
|  • Mouse Mode:                                        |
|      Upper split: Left Click | Scroll Wheel | Right   |
|      Lower area: Motion status / Clutch / Quick DPI   |
|                                                       |
|  • Trackpad Mode:                                     |
|      Full edge-to-edge multi-touch surface            |
|      (subtle gesture/connection feedback overlay)     |
|                                                       |
|  • Keyboard (IME) Mode:                               |
|      Compact live input preview / shortcut strip      |
|      + System Android IME anchored via IME insets     |
|                                                       |
|  • Trackpad + Keyboard Combo Mode:                    |
|      Upper: Multi-touch Trackpad surface              |
|      Divider: Quick bar (Expand KB / IME / OS keys)   |
|      Lower: Emulated Full Keyboard (Esc, F1-F12,      |
|             QWERTY, Sticky Modifiers, Arrows)         |
|                                                       |
+-------------------------------------------------------+
|  [ Bottom Expressive Control Dock ]                   |
|  Mode Switcher (Mouse | Trackpad | Combo)  [IME Key]  |
+-------------------------------------------------------+
```

- **Aesthetic Multi-Device Switcher** (triggered from the Top Utility Strip):
  - Opens an expressive modal sheet or expandable floating deck listing saved hosts as morphing cards/tiles with live status indicators, host OS badges, quick-switch tap action, and an "Add / Pair Device" action.
  - Switching hosts animates state transitions smoothly with spring motion and tactile confirmation on connect.
- **Settings & Calibration Sheet**:
  - Accessible from the top bar without leaving the active session.
  - Sections: Mouse Mode (DPI slider, acceleration, sensor calibration/re-center), Trackpad Mode (sensitivity, natural scroll, 3/4/5-finger gesture customization), Haptics (intensity + test tap), Host Devices (OS override, rename, forget).

---

## 4. Recommended Architecture & Package Structure

Use clean, unidirectional data flow (MVVM / MVI with Kotlin `StateFlow` and Coroutines) under `com.uncanny.polygamouse`:

```text
com.uncanny.polygamouse/
├── data/
│   ├── bluetooth/
│   │   ├── HidDescriptors.kt          # Composite Mouse + Keyboard + Consumer Control descriptors
│   │   ├── HidReportEncoder.kt        # Pure Kotlin byte-array builders (unit-testable)
│   │   ├── BluetoothHidController.kt  # BluetoothHidDevice lifecycle, wake-up pulse, background sender
│   │   ├── HostOsDetector.kt          # SDP/PnP/CoD/name heuristics + override resolver
│   │   └── HidForegroundService.kt    # Keeps HID session alive reliably
│   ├── sensors/
│   │   ├── AirMouseSensorEngine.kt    # Accelerometer + Gyro fusion, ZUPT drift filter, DPI scaling
│   └── storage/
│       └── DevicePreferencesRepo.kt   # DataStore persistence for paired hosts, OS overrides, DPI, haptics
├── domain/
│   ├── model/                         # InputMode, HostDevice, HostOs, GestureAction, HapticProfile
│   ├── gesture/
│   │   ├── MultiTouchGestureEngine.kt # 1-to-5 finger state machine (pure logic, unit-testable)
│   │   └── OsShortcutMapper.kt        # Maps GestureAction + HostOs -> HID keyboard/mouse/consumer reports
│   └── haptic/
│       └── TapticHapticEngine.kt      # VibrationEffect.Composition primitives + API 28-29 fallbacks
└── ui/
    ├── theme/                         # Material 3 Expressive theme, MotionScheme, typography, shapes
    ├── components/                    # DeviceSwitcherSheet, ModeDock, QuickSettingsSheet
    ├── mouse/                         # Physical/Air Mouse mode composable
    ├── trackpad/                      # Multi-touch Trackpad mode composable
    ├── keyboard/                      # Emulated full keyboard (F-keys, sticky modifiers) + IME bridge
    └── combo/                         # Trackpad + Keyboard split/fullscreen mode composable
```

---

## 5. Phased Execution Roadmap for the Android Agent

1. **Phase 1 — Foundation, Skills & Compose Migration**
   - Install official Android skills (`android skills add --all --project=.`).
   - Invoke `migrate-to-compose`, `edge-to-edge`, `navigation-3`, and `navigation-event`.
   - Update `gradle/libs.versions.toml` and `app/build.gradle.kts` with Jetpack Compose BOM, `material3` (1.5.0+ Expressive), `datastore-preferences`, `coroutines`, and `lifecycle-runtime-compose`.
   - Set up the Material 3 Expressive theme scaffold and top-level skeleton shell.

2. **Phase 2 — Clientless Bluetooth HID Core & Multi-Device Manager**
   - Invoke `permission-security` and `anr-audit`.
   - Implement `HidDescriptors`, `HidReportEncoder`, `BluetoothHidController` (with background report coalescing, idle wake-up pulse, click-and-drag state preservation), `HidForegroundService`, and `HostOsDetector`.
   - Build `DevicePreferencesRepo` and the Multi-Device Switcher UI with pairing, auto-reconnect, and per-device OS override.

3. **Phase 3 — Haptic Engine & Multi-Touch Trackpad Mode**
   - Implement `TapticHapticEngine` with macOS-style click, tick, and gesture-commit primitives.
   - Build `MultiTouchGestureEngine` (1–5 fingers) and `OsShortcutMapper` (macOS + Windows + Linux mappings).
   - Wire into the edge-to-edge Trackpad composable using `jetpack-compose-performance` best practices (zero recomposition in pointer loops).

4. **Phase 4 — Physical / Air Mouse Mode (Accelerometer + Sensor Fusion)**
   - Implement `AirMouseSensorEngine` (accelerometer + gyro fusion, dead-zone ZUPT drift filtering, clutch/re-center, DPI scaling).
   - Build Mouse Mode UI skeleton (Left/Right buttons, Scroll Wheel with detent haptics, live DPI adjustment).

5. **Phase 5 — Native IME Bridge & Trackpad + Full Keyboard Combo Mode**
   - Implement the IME-to-HID bridge (using `WindowInsetsRulers.Ime` from `edge-to-edge`) so the user's own Android keyboard can be toggled anytime from any mode.
   - Build the full hardware-emulated keyboard (`Esc`, `F1–F12`, `Fn`, arrows, sticky/latched modifiers, OS-aware labels) and the Trackpad + Keyboard split/fullscreen combo mode.

6. **Phase 6 — Adaptive Polish, Performance Audit & Verification**
   - Invoke `adaptive`, `jetpack-compose-performance`, `testing-setup`, `android-profiler`, and `r8-analyzer`.
   - Write unit tests for `HidReportEncoder`, `MultiTouchGestureEngine`, `OsShortcutMapper`, and `AirMouseSensorEngine`.
   - Verify end-to-end on a physical Android device paired with both a macOS and a Windows host using `android-cli`.
