# Polygamouse Project Guidelines

## Build & Verification
- Verify code changes with `:app:assembleDebug :app:testDebugUnitTest` (includes real-trace `ImuTraceReplayTest`).
- Never commit, push, or publish releases unless explicitly requested.

## Bluetooth HID (`BluetoothHidController`)
- `HidDeviceService.registerApp()` fails when the app is not foreground; retry on `ON_RESUME` and queue pending connects until registration succeeds.
- Serialize host switches: `disconnect` → wait for `STATE_DISCONNECTED` + settle delay (`180 ms`) → `connect`, with automatic fallback reconnect to the previous host on failure.
- Mask `onGetReport` report IDs to unsigned bytes (`and 0xFF`).
- Keep `TopUtilityStrip` switcher backed by `recentHostsForPill()` (15-min rolling window, deterministically sorted, instant clock refresh on connect) and lock switching UI across `Disconnecting → Connecting → Connected/Fallback`.

## Motion Engine (`AirMouseSensorEngine`)
- Keep sensor callbacks strictly O(1) and zero-allocation.
- **Surface mode**: never apply moving Mahony gravity correction during horizontal slides (causes gravity poisoning and reverse rebounds); keep ZUPT driven by raw-sensor variance (SHOE), and preserve the 4-gate Air-vs-Surface landing detector (never recalibrate in mid-air).
- **Air mode**: use timestamped time-bounded stillness windows (covering ≥ 1.6 cycles of 10 Hz tremor), gravity magnitude-confidence gating, `OneEuroFilter.resetToRest()` (never bare `hasPrev = false`), exact integer `dtNs`, elastic recoil suppression, and click-jolt stabilization.
- Always run `AirMouseMotionProcessorTest` and `ImuTraceReplayTest` after touching motion math.

## UI, Material 3 Expressive & Performance
- Keep `Air` as the default mouse tracking mode (fallback to `SURFACE` if `!hasGyroscope`), positioned left of `Surface`.
- Default **4-finger swipes** are inverted relative to 3-finger swipes (`MultiTouchGestureEngine`).
- Default **Mouse Mode scroll wheel** direction is inverted relative to Trackpad `naturalScroll` (`ScrollWheelControl`).
- Use reserved fixed-height rails (`MotionStatusRail`, `6.dp` top wavy rail) so transient progress indicators never shift layout vertically.
- On `surfaceContainer` decks, pass explicit `ToggleButtonDefaults.colors(containerColor = surfaceContainerHigh, ...)` so unselected segments remain crisp in both Light and Dark themes.
- Avoid per-frame Composition-phase shape/color/border animations on frequently pressed/dragged surfaces: use draw-phase `drawBehind`/`drawWithCache`, cached inset `Stroke`s (with positive-dimension guards), and `graphicsLayer`. When replacing `Surface`, preserve `LocalContentColor`, `Role.Button`, and rounded `Outline` clipping.
- Adaptive breakpoints (pure Compose `BoxWithConstraints`): `SideModeRail` at `>= 600.dp`, 2-pane `MouseScreen` at `>= 660.dp` with control deck `>= 336.dp`, sheets capped at `580.dp`, `ComboScreen` toolbar/keyboard capped at `980.dp`, `TrackpadScreen` click bar capped at `880.dp`.
- Keep backend work idle when disconnected (`activeDevice == null` fast-return in `BluetoothHidController`, `OsShortcutMapper` skipped, `sensorEngine` gated on `isConnected || isRecordingTrace`) — never disable UI controls.
- Apply `.imePadding()` strictly to the floating bottom overlay (`ImeHidBridgeStrip` + `BottomModeDock`), never the outer layout wrapping the active surface; keep `ImeHidBridge` using minimal LCP+LCS + bounded word-anchored multi-hunk diff, OS-aware safe word-jump cursor sync (`appendSmartMove`), and wrapped `verticalScroll` with caret auto-scroll (`scrollTo`).
- Share `ScrollFlingPhysics` (weighted flick boost + two-phase free-spin/detent decay + touch-to-catch) across both Mouse Mode scroll wheel and Trackpad 2F fling; in `awaitEachGesture`, cancel `flingJob` **only after** `awaitPointerEvent()` sees an active touch down (never at the top of the loop). Keep debug/trace controls (e.g. `showImuTraceButton`) hidden by default under **Settings → Advanced**.
- Visually inspect Phone Dark, Phone Light, Foldable, and Tablet Compose previews when changing layouts or theme contrast.

## Haptics (`TapticHapticEngine`)
- On LRA actuators (e.g., Pixel 9a), avoid faint `PRIMITIVE_LOW_TICK` (`< 0.5×`) for physical transitions users must feel while moving their hand. Use distinct, crisp cues (e.g., `PRIMITIVE_CLICK` ~`0.95×` on lift, `PRIMITIVE_THUD` ~`1.0×` on land/recalibrate).
