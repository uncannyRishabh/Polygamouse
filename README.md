![Polygamouse Banner](banner.svg)

# Polygamouse

Turn your Android phone into a **clientless Bluetooth HID mouse, multi-touch trackpad, and keyboard** for macOS, Windows, Linux, iPadOS, iOS (iPhone), and Android—no companion software, drivers, or Wi-Fi required.

Built with **Jetpack Compose** and **Material 3 Expressive** (dynamic wallpaper colors, Light/Dark/System switching, spring motion, and adaptive Phone/Foldable/Tablet layouts).

---

## Features

- **Clientless Bluetooth HID Engine**
  - Registers natively via Android's `BluetoothHidDevice` API using a composite descriptor: 5-button 16-bit precision mouse (vertical + horizontal AC Pan scroll), 6KRO keyboard, and Consumer Control (media, volume, brightness, search).
  - ~125 Hz coalesced background report loop, idle sniff-mode wake-up pulse, click-and-drag state preservation, unsigned report ID handling (`onGetReport` / `onSetReport` / `onSetProtocol`), foreground-safe auto re-registration, and a `connectedDevice` foreground service.
  - Serialized host handoff (`disconnect → wait for STATE_DISCONNECTED + settle → connect`) with automatic fallback reconnect to the previous host if switching fails.
- **Mouse Mode (Air Default & Surface)**
  - **Air Mouse (Default)**: VR/joystick-inspired gyroscope pointing with a time-bounded 160 ms tremor stillness window, dual-tier thermal bias healing, gravity magnitude-confidence gating, elastic wrist-recoil suppression, `OneEuroFilter` smoothing, and click-jolt stabilization (falls back to Surface automatically when no gyroscope is present).
  - **Surface Tracking**: Pure-IMU 6-DOF gravity manifold with raw-sensor variance ZUPT (SHOE), 3-sample median snag filter, 2nd-order LPF, **Adaptive** (rough/sloped surfaces) or **Flat Desk** profiles, and a 4-gate **Air-vs-Surface landing detector** that pauses when lifted and silently re-anchors only when set back down on a real surface.
  - Tactile molded `LMB` / `RMB` / `Back` / `Forward` buttons, center-lit detent scroll wheel with **weighted two-phase free-spin fling** (inverted default relative to Trackpad, flips with Natural scrolling, touch-to-catch), crisp lift & recalibrated LRA haptics, zero-shift calibration status rail, clutch hold / lock toggle, and tabular per-device DPI & acceleration controls.
  - Optional **IMU trace recorder** CTA hidden by default under **Settings → Advanced**.
- **Multi-Touch Trackpad Mode**
  - Full **1-to-5 finger** gesture engine: tap-to-click, click-and-drag, two-finger right-click/scroll/pinch/smart zoom with **weighted two-phase inertial fling** (silent, zero scroll haptics), and customizable 3-, 4-, and 5-finger swipes and pinches (Mission Control / Task View, App Exposé, Spaces / Virtual Desktops, Launchpad, Show Desktop, and optional three-finger drag).
  - **4-finger swipe directions** are inverted relative to 3-finger swipes.
  - Joined 2-segment click bar and **Taptic-Style Haptics** (`VibrationEffect.Composition`) with Off / Light / Medium / Firm intensity levels.
- **Combo Mode, Vector Keyboard & Native IME Bridge**
  - Split Trackpad with dedicated **Left / Right Click** buttons + compact hardware-emulated keyboard (`Esc`, `F1–F12`, `Fn` toggle with Material Rounded vector media/brightness/system icons, arrow cluster, navigation keys, hold-to-repeat, and latched-dot / locked-underline modifiers) with a fullscreen toggle.
  - Floating **Android IME composer pill** accessible from any mode: **only** the input box and bottom navbar rise above the keyboard (keeping the top bar and active input surface stationary), with a wrapped **scrollable multi-line box** (up to ~3 lines with caret auto-scroll up and down), **multi-hunk word-anchored diffing** for fast mid-sentence voice-typing autocorrects, **OS-native word-jump cursor sync** (`Option+Arrow` on macOS/iOS, `Ctrl+Arrow` on Windows/Linux/Android), long-press repeating Backspace, fast-burst bulk HID cadence, and direct OS Enter key mapping.
- **Power & Disconnected Efficiency**
  - When no host device is connected, backend HID queues, shortcut mapping, and 125 Hz IMU sensor loops stay idle while the entire UI remains interactive and tactile.
- **Recent-Host Pill Switcher & Clean Host Management**
  - Unified swipeable top pill with right-side M3 Expressive capsule indicators covering hosts connected within the **last 15 minutes** (plus any currently active host), long-name truncation, `LoadingIndicator` transition spinner, and optimistic **switch-locking** until connection settles or falls back.
  - Clean **Host Devices** sheet showing saved hosts in a grouped connected list with expandable OS override chips, plus **Search Nearby Devices** (Classic BT discovery) and **Make Discoverable** directly inside the sheet.
  - Automatic host OS detection with manual overrides for macOS, Windows, Linux, iPadOS, iOS, and Android. *(On iPhone, enable **Settings → Accessibility → Touch → AssistiveTouch** to show the cursor.)*
- **Material 3 Expressive & Adaptive Layouts**
  - **Appearance** controls in Settings: connected `System | Light | Dark` toggle + **Dynamic colors** switch (Android 12+) with contrast-boosted fallback palettes.
  - Pure Compose `BoxWithConstraints` adaptation: left-edge `SideModeRail` at `>= 600.dp`, 2-pane `MouseScreen` at `>= 660.dp`, laptop-style stacked `ComboScreen` (`<= 980.dp`), balanced Trackpad click bar (`<= 880.dp`), and centered modal sheets (`<= 580.dp`).

---

## Requirements

- **Android**: Android 9 (API 28) or higher with Bluetooth support.
- **Host Device**: Any Bluetooth HID-capable computer, tablet, phone (Android / iPhone), or TV.
- **Motion Mouse**: Accelerometer required for Surface Tracking; gyroscope recommended for Surface stabilization and required for Air Mouse mode.

---

## Installation

### Install via APK (Releases)

1. Download the latest APK from [GitHub Releases](https://github.com/uncannyRishabh/Polygamouse/releases).
2. Enable **USB Debugging** on your Android device (or install directly from your file manager):

```bash
adb devices
adb install -r Polygamouse-v1.2-debug.apk
```

### Build from Source

Requires JDK 11+ and Android SDK (API 37).

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## Getting Started

1. Open **Polygamouse** and grant the requested Bluetooth and notification permissions.
2. Tap the top device pill to open **Host Devices**, then use **Search Nearby Devices** or **Make Discoverable** to pair with your computer, tablet, or phone.
3. Once connected, switch between **Mouse**, **Trackpad**, and **Combo** modes from the bottom dock (or side rail on tablets/foldables), swipe the top pill to switch between recent hosts, or tap the keyboard button anytime to type with your system IME.

---

## Testing

Run the JVM unit test suite (86 tests covering HID report encoding, multi-touch gesture engine, weighted scroll fling physics, OS shortcut mapping, recent-host pill switching, IME multi-hunk diffing & OS word-jump cursor sync, Air/Surface motion physics, and real-trace CSV replays):

```bash
./gradlew testDebugUnitTest
```

Project-specific development guidelines for Antigravity live in [GEMINI.md](GEMINI.md).

---

## Inspiration

Core Bluetooth HID architecture inspired by [GhostBoard](https://github.com/ToxicOrca/ghostboard-android-bluetooth-mouse-keyboard).
