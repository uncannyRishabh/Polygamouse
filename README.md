![Polygamouse Banner](banner.png)

# Polygamouse

Turn your Android phone into a **clientless Bluetooth HID mouse, multi-touch trackpad, and keyboard** for macOS, Windows, Linux, iPadOS, and Android—no companion software, drivers, or Wi-Fi required.

Built with **Jetpack Compose** and **Material 3 Expressive** (dynamic color, spring motion, and adaptive layouts).

---

## Features

- **Clientless Bluetooth HID Engine**
  - Registers natively via Android's `BluetoothHidDevice` API using a composite descriptor: 5-button 16-bit precision mouse (vertical + horizontal AC Pan scroll), 6KRO keyboard, and Consumer Control (media, volume, brightness, search).
  - ~125Hz coalesced background report loop, idle sniff-mode wake-up pulse, click-and-drag state preservation, and a `connectedDevice` foreground service.
- **Mouse Mode (Surface & Air)**
  - **Surface Tracking**: Gyro-locked gravity manifold with One-Euro adaptive filtering, lift-off cutoff, button-tap spike suppression, and **Adaptive** (rough/sloped surfaces) or **Flat Desk** profiles.
  - **Air Mouse**: Drift-suppressed gyroscope yaw/pitch mid-air pointing.
  - Dedicated Left/Right click zones, detent scroll wheel, quick clutch/re-center, and per-device DPI & acceleration tuning.
- **Multi-Touch Trackpad Mode**
  - Full **1-to-5 finger** gesture engine: tap-to-click, click-and-drag, two-finger right-click/scroll/pinch/smart zoom, and customizable 3-, 4-, and 5-finger swipes and pinches (Mission Control / Task View, App Exposé, Spaces / Virtual Desktops, Launchpad, Show Desktop, and optional three-finger drag).
  - **Taptic-Style Haptics**: `VibrationEffect.Composition` tactile profiles for press-down, release detent, secondary click, scroll ticks, gesture commits, and drag lock (Off / Light / Medium / Firm).
- **Combo Mode & Native IME Keyboard**
  - Split Trackpad + full hardware-emulated keyboard (`Esc`, `F1–F12`, `Fn` toggle for media/brightness/system keys, arrow cluster, navigation keys, hold-to-repeat, and sticky/latched/locked modifiers) with a fullscreen toggle.
  - Toggle your own system **Android IME keyboard** anytime from any mode.
- **Multi-Device Switcher & Host OS Detection**
  - Save and switch between multiple paired hosts with per-device settings (DPI, trackpad speed, scroll direction, OS profile).
  - Automatically detects the host OS (with manual override for macOS, Windows, Linux, iPadOS, and Android) to adapt modifier labels, gesture shortcuts, and default scroll direction.

---

## Requirements

- **Android**: Android 9 (API 28) or higher with Bluetooth support.
- **Host Device**: Any Bluetooth HID-capable computer, tablet, or TV.
- **Motion Mouse**: Accelerometer required for Surface Tracking; gyroscope recommended for Surface stabilization and required for Air Mouse mode.

---

## Installation

### Install via APK (ADB)

1. Enable **USB Debugging** on your Android device and connect it to your computer.
2. Verify the device is recognized:

```bash
adb devices
```

3. Install the downloaded APK directly:

```bash
adb install -r path/to/polygamouse.apk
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
2. Open the **Device Switcher** from the top bar and make your phone discoverable.
3. On your computer, open **Bluetooth Settings** and pair with **Polygamouse**.
4. Once connected, switch between **Mouse**, **Trackpad**, and **Combo** modes from the bottom dock, or tap the keyboard button anytime to type with your system IME.

---

## Testing

Run the JVM unit test suite (HID report encoding, multi-touch gesture engine, OS shortcut mapping, and motion mouse processing):

```bash
./gradlew testDebugUnitTest
```

---

## Inspiration

Core Bluetooth HID architecture inspired by [GhostBoard](https://github.com/ToxicOrca/ghostboard-android-bluetooth-mouse-keyboard).
