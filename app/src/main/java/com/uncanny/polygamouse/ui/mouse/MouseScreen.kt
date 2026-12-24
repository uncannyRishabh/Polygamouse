package com.uncanny.polygamouse.ui.mouse

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Desk
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.uncanny.polygamouse.data.sensors.SurfaceDiagnostics
import com.uncanny.polygamouse.domain.model.MouseButtons
import com.uncanny.polygamouse.domain.model.MouseTrackingMode
import com.uncanny.polygamouse.domain.model.SurfaceCalibrationState
import com.uncanny.polygamouse.ui.theme.PolygamouseTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Physical Desk Mouse & Optional Air Mouse Mode:
 *  - Upper hardware split: Left Click | Notched Scroll Wheel | Right Click
 *  - Lower zone: Desk Surface / Air (Gyro) switcher, smart tilt-calibration diagnostics
 *    with auto-recalibrate warnings, Hold-to-Move Clutch / Lock toggle, and live DPI slider.
 */
@Composable
fun MouseScreen(
    trackingMode: MouseTrackingMode,
    surfaceDiagnostics: SurfaceDiagnostics,
    dpi: Int,
    accelerationEnabled: Boolean,
    naturalScroll: Boolean,
    hasGyroscope: Boolean,
    hasMotionSensor: Boolean,
    isCalibrating: Boolean,
    motionActive: Boolean,
    isRecordingTrace: Boolean = false,
    onToggleTraceRecording: () -> Unit = {},
    onTrackingModeChange: (MouseTrackingMode) -> Unit,
    onClutchChanged: (Boolean) -> Unit,
    onRecalibrate: () -> Unit,
    onDpiChange: (Int) -> Unit,
    onAccelerationToggle: (Boolean) -> Unit,
    onButtonState: (Int, Boolean) -> Unit,
    onScroll: (Int) -> Unit,
    onHapticClickDown: () -> Unit,
    onHapticClickRelease: () -> Unit,
    onHapticSecondaryClick: () -> Unit,
    onHapticScrollTick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var clutchLocked by remember { mutableStateOf(false) }

    val needsRecalibrationAttention = trackingMode == MouseTrackingMode.SURFACE && (
        surfaceDiagnostics.state == SurfaceCalibrationState.TILT_DRIFTED ||
            surfaceDiagnostics.state == SurfaceCalibrationState.SURFACE_TOO_STEEP ||
            surfaceDiagnostics.state == SurfaceCalibrationState.HOLD_STILL
        )

    val isWarningState = trackingMode == MouseTrackingMode.SURFACE && (
        needsRecalibrationAttention || surfaceDiagnostics.state == SurfaceCalibrationState.LIFTED
        )

    val borderColor = when {
        needsRecalibrationAttention -> MaterialTheme.colorScheme.error.copy(alpha = 0.78f)
        motionActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }

    val clickBay: @Composable (Modifier) -> Unit = { bayModifier ->
        Column(
            modifier = bayModifier,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MouseHardwareButton(
                    label = "LMB",
                    subtitle = "Left Click",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onPressChanged = { pressed ->
                        if (pressed) onHapticClickDown() else onHapticClickRelease()
                        onButtonState(MouseButtons.LEFT, pressed)
                    }
                )

                ScrollWheelControl(
                    naturalScroll = naturalScroll,
                    onScroll = { notches ->
                        onHapticScrollTick()
                        onScroll(notches)
                    },
                    onMiddleClick = { pressed ->
                        if (pressed) onHapticClickDown() else onHapticClickRelease()
                        onButtonState(MouseButtons.MIDDLE, pressed)
                    },
                    modifier = Modifier
                        .width(74.dp)
                        .fillMaxHeight()
                )

                MouseHardwareButton(
                    label = "RMB",
                    subtitle = "Right Click",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onPressChanged = { pressed ->
                        if (pressed) onHapticSecondaryClick() else onHapticClickRelease()
                        onButtonState(MouseButtons.RIGHT, pressed)
                    }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AuxMouseButton(
                    label = "Back",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onPressChanged = { pressed ->
                        if (pressed) onHapticClickDown()
                        onButtonState(MouseButtons.BACK, pressed)
                    }
                )
                AuxMouseButton(
                    label = "Forward",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onPressChanged = { pressed ->
                        if (pressed) onHapticClickDown()
                        onButtonState(MouseButtons.FORWARD, pressed)
                    }
                )
            }
        }
    }

    val controlDeck: @Composable (Modifier) -> Unit = { deckModifier ->
        Surface(
            modifier = deckModifier,
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(28.dp),
            border = BorderStroke(
                width = if (motionActive || needsRecalibrationAttention) 1.5.dp else 1.dp,
                color = borderColor
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Mode toggle: Air (default, left) vs Surface (right)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = trackingMode == MouseTrackingMode.AIR,
                        enabled = hasGyroscope,
                        onClick = {
                            onHapticClickDown()
                            onTrackingModeChange(MouseTrackingMode.AIR)
                        },
                        label = { Text(MouseTrackingMode.AIR.label) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Air,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    FilterChip(
                        selected = trackingMode == MouseTrackingMode.SURFACE,
                        onClick = {
                            onHapticClickDown()
                            onTrackingModeChange(MouseTrackingMode.SURFACE)
                        },
                        label = { Text(MouseTrackingMode.SURFACE.label) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Desk,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    Spacer(Modifier.weight(1f))

                    FilledTonalIconButton(
                        onClick = {
                            onHapticClickDown()
                            onToggleTraceRecording()
                        },
                        enabled = hasMotionSensor,
                        colors = if (isRecordingTrace) {
                            IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        } else {
                            IconButtonDefaults.filledTonalIconButtonColors()
                        }
                    ) {
                        Icon(
                            imageVector = if (isRecordingTrace) {
                                Icons.Rounded.StopCircle
                            } else {
                                Icons.Rounded.FiberManualRecord
                            },
                            contentDescription = if (isRecordingTrace) {
                                "Stop IMU trace recording"
                            } else {
                                "Record IMU CSV trace"
                            }
                        )
                    }

                    if (needsRecalibrationAttention) {
                        FilledIconButton(
                            onClick = {
                                onHapticClickDown()
                                onRecalibrate()
                            },
                            enabled = hasMotionSensor
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CenterFocusStrong,
                                contentDescription = "Recalibrate surface tilt now"
                            )
                        }
                    } else {
                        FilledTonalIconButton(
                            onClick = {
                                onHapticClickDown()
                                onRecalibrate()
                            },
                            enabled = hasMotionSensor
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CenterFocusStrong,
                                contentDescription = "Re-center and calibrate surface"
                            )
                        }
                    }
                }

                // Smart Calibration & Tilt Status Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isWarningState) {
                            Icons.Rounded.WarningAmber
                        } else {
                            Icons.Rounded.Sensors
                        },
                        contentDescription = null,
                        tint = when {
                            needsRecalibrationAttention -> MaterialTheme.colorScheme.error
                            surfaceDiagnostics.state == SurfaceCalibrationState.LIFTED &&
                                trackingMode == MouseTrackingMode.SURFACE -> MaterialTheme.colorScheme.tertiary
                            motionActive -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                !hasMotionSensor -> "No motion sensor"
                                trackingMode == MouseTrackingMode.AIR -> when {
                                    isCalibrating -> "Calibrating…"
                                    motionActive -> "Air tracking"
                                    else -> "Paused"
                                }
                                surfaceDiagnostics.state == SurfaceCalibrationState.CALIBRATED && motionActive ->
                                    "Tracking"
                                else -> surfaceDiagnostics.statusHint
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = if (needsRecalibrationAttention) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Text(
                            text = when {
                                trackingMode == MouseTrackingMode.AIR -> "Tilt phone to point"
                                surfaceDiagnostics.state == SurfaceCalibrationState.CALIBRATED ->
                                    "Ready — pauses when lifted"
                                surfaceDiagnostics.state == SurfaceCalibrationState.LIFTED ->
                                    "Set down steadily to resume"
                                surfaceDiagnostics.state == SurfaceCalibrationState.TILT_DRIFTED ->
                                    "Rest on surface to recalibrate"
                                surfaceDiagnostics.state == SurfaceCalibrationState.SURFACE_TOO_STEEP ->
                                    "Lay flatter or switch to Air"
                                else -> "Slide phone like a mouse"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Permanent 4.dp status rail: subtle hairline when idle, smoothly crossfades into
                // determinate progress during calibration/landing so the layout NEVER shifts vertically.
                val showProgress = (trackingMode == MouseTrackingMode.AIR && isCalibrating) ||
                    (trackingMode == MouseTrackingMode.SURFACE && (
                        surfaceDiagnostics.state == SurfaceCalibrationState.CALIBRATING ||
                            ((surfaceDiagnostics.state == SurfaceCalibrationState.LIFTED ||
                                surfaceDiagnostics.state == SurfaceCalibrationState.TILT_DRIFTED) &&
                                surfaceDiagnostics.calibrationProgress > 0f)
                        ))
                val progressAlpha by animateFloatAsState(
                    targetValue = if (showProgress) 1f else 0f,
                    label = "calRailAlpha"
                )
                val targetProgress = when {
                    trackingMode == MouseTrackingMode.AIR && isCalibrating -> null
                    else -> surfaceDiagnostics.calibrationProgress.coerceIn(0f, 1f)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
                                shape = CircleShape
                            )
                    )
                    if (progressAlpha > 0.01f) {
                        if (targetProgress == null) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape)
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { targetProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape)
                            )
                        }
                    }
                }

                // Hold-to-Move Clutch Pad + Lock Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ClutchHoldPad(
                        enabled = hasMotionSensor,
                        active = motionActive,
                        locked = clutchLocked,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        onHoldChanged = { holding ->
                            if (!clutchLocked) {
                                if (holding) onHapticClickDown() else onHapticClickRelease()
                                onClutchChanged(holding)
                            }
                        }
                    )

                    FilledTonalButton(
                        onClick = {
                            val next = !clutchLocked
                            clutchLocked = next
                            onHapticClickDown()
                            onClutchChanged(next)
                        },
                        enabled = hasMotionSensor,
                        modifier = Modifier.height(52.dp)
                    ) {
                        Icon(
                            imageVector = if (clutchLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (clutchLocked) "Locked" else "Lock")
                    }
                }

                // Live DPI Slider + Acceleration chip
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Mouse DPI: $dpi",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        FilterChip(
                            selected = accelerationEnabled,
                            onClick = {
                                onHapticClickDown()
                                onAccelerationToggle(!accelerationEnabled)
                            },
                            label = { Text("Accel") }
                        )
                    }
                    Slider(
                        value = dpi.toFloat(),
                        onValueChange = { raw ->
                            val snapped = (raw / 50f).roundToInt() * 50
                            if (snapped != dpi) {
                                onDpiChange(snapped)
                            }
                        },
                        valueRange = 400f..3200f
                    )
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (maxWidth >= 660.dp) {
            // Adaptive 2-pane layout for unfolded foldables, tablets & landscape.
            // Keep controlDeck >= 336.dp so Air/Surface chips + Record/Recalibrate never clip.
            val deckWidth = (maxWidth * 0.40f).coerceIn(336.dp, 420.dp)
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                clickBay(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                controlDeck(Modifier.width(deckWidth))
            }
        } else {
            // Compact vertical phone layout
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                clickBay(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
                controlDeck(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun MouseHardwareButton(
    label: String,
    subtitle: String,
    onPressChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val currentCallback by rememberUpdatedState(onPressChanged)
    val corner by animateDpAsState(if (pressed) 18.dp else 30.dp, label = "btnCorner")
    val bgColor by animateColorAsState(
        if (pressed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        label = "btnBg"
    )

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .semantics { contentDescription = subtitle }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitPointerEvent()
                    if (down.changes.any { it.pressed }) {
                        pressed = true
                        currentCallback(true)
                        down.changes.forEach { it.consume() }
                        do {
                            val next = awaitPointerEvent()
                            next.changes.forEach { it.consume() }
                        } while (next.changes.any { it.pressed })
                        pressed = false
                        currentCallback(false)
                    }
                }
            },
        color = bgColor,
        shape = RoundedCornerShape(corner),
        border = BorderStroke(
            width = if (pressed) 2.dp else 1.dp,
            color = if (pressed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = if (pressed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (pressed) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                }
            )
        }
    }
}

@Composable
private fun AuxMouseButton(
    label: String,
    onPressChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val currentCallback by rememberUpdatedState(onPressChanged)
    val bgColor by animateColorAsState(
        if (pressed) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        label = "auxBg"
    )

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitPointerEvent()
                    if (down.changes.any { it.pressed }) {
                        pressed = true
                        currentCallback(true)
                        down.changes.forEach { it.consume() }
                        do {
                            val next = awaitPointerEvent()
                            next.changes.forEach { it.consume() }
                        } while (next.changes.any { it.pressed })
                        pressed = false
                        currentCallback(false)
                    }
                }
            },
        color = bgColor,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ScrollWheelControl(
    naturalScroll: Boolean,
    onScroll: (Int) -> Unit,
    onMiddleClick: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnScroll by rememberUpdatedState(onScroll)
    val currentOnMiddleClick by rememberUpdatedState(onMiddleClick)
    val currentNatural by rememberUpdatedState(naturalScroll)
    val density = LocalDensity.current
    val stepPx = remember(density) { with(density) { 14.dp.toPx() } }
    var wheelPhasePx by remember { mutableFloatStateOf(0f) }
    var active by remember { mutableStateOf(false) }

    val notchColor = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(37.dp))
            .semantics { contentDescription = "Scroll wheel" }
            .pointerInput(stepPx) {
                awaitEachGesture {
                    val down = awaitPointerEvent()
                    val first = down.changes.firstOrNull { it.pressed } ?: return@awaitEachGesture
                    first.consume()
                    active = true
                    var lastY = first.position.y
                    var accumY = 0f
                    var totalMove = 0f

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        val dy = change.position.y - lastY
                        lastY = change.position.y
                        totalMove += abs(dy)
                        wheelPhasePx = (wheelPhasePx + dy) % 24f
                        val sign = if (currentNatural) 1f else -1f
                        accumY += dy * sign

                        var notches = 0
                        while (abs(accumY) >= stepPx) {
                            notches += if (accumY > 0f) 1 else -1
                            accumY -= if (accumY > 0f) stepPx else -stepPx
                        }
                        if (notches != 0) {
                            currentOnScroll(notches)
                        }
                        change.consume()
                    }
                    active = false
                    if (totalMove < 12f) {
                        currentOnMiddleClick(true)
                        currentOnMiddleClick(false)
                    }
                }
            },
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(37.dp),
        border = BorderStroke(
            width = if (active) 1.5.dp else 1.dp,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val spacing = 16.dp.toPx()
                    val notchHeight = 3.dp.toPx()
                    val horizontalPadding = 16.dp.toPx()
                    val width = (size.width - horizontalPadding * 2).coerceAtLeast(8f)
                    val corner = CornerRadius(notchHeight / 2f, notchHeight / 2f)

                    onDrawBehind {
                        val offset = ((wheelPhasePx % spacing) + spacing) % spacing
                        var y = offset - spacing
                        while (y < size.height + spacing) {
                            val centerDist = abs(y - size.height / 2f) / (size.height / 2f)
                            val alpha = (1f - centerDist * 0.72f).coerceIn(0.12f, 1f)
                            drawRoundRect(
                                color = notchColor.copy(alpha = alpha),
                                topLeft = Offset(horizontalPadding, y),
                                size = Size(width, notchHeight),
                                cornerRadius = corner
                            )
                            y += spacing
                        }
                    }
                }
        )
    }
}

@Composable
private fun ClutchHoldPad(
    enabled: Boolean,
    active: Boolean,
    locked: Boolean,
    onHoldChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentCallback by rememberUpdatedState(onHoldChanged)
    val bgColor by animateColorAsState(
        when {
            !enabled -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.4f)
            active -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        label = "clutchBg"
    )

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitPointerEvent()
                    if (down.changes.any { it.pressed }) {
                        currentCallback(true)
                        down.changes.forEach { it.consume() }
                        do {
                            val next = awaitPointerEvent()
                            next.changes.forEach { it.consume() }
                        } while (next.changes.any { it.pressed })
                        currentCallback(false)
                    }
                }
            },
        color = bgColor,
        shape = RoundedCornerShape(18.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Text(
                text = when {
                    !enabled -> "Unavailable"
                    locked -> "Tracking Locked On"
                    active -> "Moving Cursor…"
                    else -> "Hold to Move"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (active) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Preview(name = "Mouse Phone", device = Devices.PHONE, showBackground = true)
@Preview(name = "Mouse Foldable", device = Devices.FOLDABLE, showBackground = true)
@Preview(name = "Mouse Tablet", device = Devices.TABLET, showBackground = true)
@Composable
private fun MouseScreenFormFactorPreview() {
    PolygamouseTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            MouseScreen(
                trackingMode = MouseTrackingMode.AIR,
                surfaceDiagnostics = SurfaceDiagnostics(state = SurfaceCalibrationState.CALIBRATED),
                dpi = 1200,
                accelerationEnabled = true,
                naturalScroll = true,
                hasGyroscope = true,
                hasMotionSensor = true,
                isCalibrating = false,
                motionActive = false,
                onTrackingModeChange = {},
                onClutchChanged = {},
                onRecalibrate = {},
                onDpiChange = {},
                onAccelerationToggle = {},
                onButtonState = { _, _ -> },
                onScroll = {},
                onHapticClickDown = {},
                onHapticClickRelease = {},
                onHapticSecondaryClick = {},
                onHapticScrollTick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
