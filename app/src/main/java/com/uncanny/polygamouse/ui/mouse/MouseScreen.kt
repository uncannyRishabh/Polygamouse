package com.uncanny.polygamouse.ui.mouse

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.uncanny.polygamouse.data.sensors.SurfaceDiagnostics
import com.uncanny.polygamouse.domain.gesture.ScrollFlingPhysics
import com.uncanny.polygamouse.domain.model.MouseButtons
import com.uncanny.polygamouse.domain.model.MouseTrackingMode
import com.uncanny.polygamouse.domain.model.SurfaceCalibrationState
import com.uncanny.polygamouse.ui.theme.PolygamouseTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Physical Desk Mouse & Optional Air Mouse Mode:
 *  - Upper hardware split: Left Click | Notched Scroll Wheel | Right Click
 *  - Lower zone: Desk Surface / Air (Gyro) switcher, smart tilt-calibration diagnostics
 *    with auto-recalibrate warnings, Hold-to-Move Clutch / Lock toggle, and live DPI slider.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    showImuTraceButton: Boolean = false,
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
            shape = RoundedCornerShape(30.dp),
            tonalElevation = 2.dp,
            border = if (motionActive || needsRecalibrationAttention) {
                BorderStroke(1.5.dp, borderColor)
            } else {
                null
            }
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Connected M3 Expressive Mode Switcher: Air (default, left) | Surface (right)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val modeToggleColors = ToggleButtonDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        checkedContainerColor = MaterialTheme.colorScheme.primary,
                        checkedContentColor = MaterialTheme.colorScheme.onPrimary
                    )
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ToggleButton(
                            checked = trackingMode == MouseTrackingMode.AIR,
                            enabled = hasGyroscope,
                            onCheckedChange = {
                                onHapticClickDown()
                                onTrackingModeChange(MouseTrackingMode.AIR)
                            },
                            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                            colors = modeToggleColors,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Air,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(MouseTrackingMode.AIR.label, maxLines = 1)
                        }
                        ToggleButton(
                            checked = trackingMode == MouseTrackingMode.SURFACE,
                            onCheckedChange = {
                                onHapticClickDown()
                                onTrackingModeChange(MouseTrackingMode.SURFACE)
                            },
                            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                            colors = modeToggleColors,
                            modifier = Modifier
                                .weight(1.15f)
                                .height(42.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Desk,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(MouseTrackingMode.SURFACE.label, maxLines = 1)
                        }
                    }

                    if (showImuTraceButton || isRecordingTrace) {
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

                // Smart Calibration & Tilt Status Row with expressive semantic squircle badge
                val statusContainer by animateColorAsState(
                    targetValue = when {
                        needsRecalibrationAttention -> MaterialTheme.colorScheme.errorContainer
                        surfaceDiagnostics.state == SurfaceCalibrationState.LIFTED &&
                            trackingMode == MouseTrackingMode.SURFACE -> MaterialTheme.colorScheme.secondaryContainer
                        motionActive -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                    },
                    label = "mouseStatusBg"
                )
                val statusTint by animateColorAsState(
                    targetValue = when {
                        needsRecalibrationAttention -> MaterialTheme.colorScheme.onErrorContainer
                        surfaceDiagnostics.state == SurfaceCalibrationState.LIFTED &&
                            trackingMode == MouseTrackingMode.SURFACE -> MaterialTheme.colorScheme.onSecondaryContainer
                        motionActive -> MaterialTheme.colorScheme.onTertiaryContainer
                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    label = "mouseStatusTint"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = statusContainer,
                        shape = RoundedCornerShape(13.dp),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isWarningState) {
                                    Icons.Rounded.WarningAmber
                                } else {
                                    Icons.Rounded.Sensors
                                },
                                contentDescription = null,
                                tint = statusTint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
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
                val targetProgress = when {
                    trackingMode == MouseTrackingMode.AIR && isCalibrating -> null
                    else -> surfaceDiagnostics.calibrationProgress.coerceIn(0f, 1f)
                }
                MotionStatusRail(
                    visible = showProgress,
                    progress = targetProgress,
                    modifier = Modifier.fillMaxWidth()
                )

                // Hold-to-Move Clutch Pad + expressive Lock Toggle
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
                            .height(54.dp),
                        onHoldChanged = { holding ->
                            if (!clutchLocked) {
                                if (holding) onHapticClickDown() else onHapticClickRelease()
                                onClutchChanged(holding)
                            }
                        }
                    )

                    val lockCorner by animateDpAsState(
                        targetValue = if (clutchLocked) 27.dp else 18.dp,
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        label = "lockCorner"
                    )
                    FilledTonalButton(
                        onClick = {
                            val next = !clutchLocked
                            clutchLocked = next
                            onHapticClickDown()
                            onClutchChanged(next)
                        },
                        enabled = hasMotionSensor,
                        shape = RoundedCornerShape(lockCorner),
                        colors = if (clutchLocked) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        },
                        modifier = Modifier.height(54.dp)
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

                // Live DPI Slider with tabular numeric pill + Acceleration chip
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "DPI",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = dpi.toString(),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFeatureSettings = "tnum",
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MouseHardwareButton(
    label: String,
    subtitle: String,
    onPressChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val currentCallback by rememberUpdatedState(onPressChanged)
    val cornerState = animateDpAsState(
        targetValue = if (pressed) 18.dp else 30.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "btnCorner"
    )
    val scaleState = animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "btnScale"
    )
    val bgColorState = animateColorAsState(
        targetValue = if (pressed) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        label = "btnBg"
    )
    val borderColor = MaterialTheme.colorScheme.primary
    val borderWidthPx = with(LocalDensity.current) { 2.dp.toPx() }
    val borderStroke = remember(borderWidthPx) { Stroke(width = borderWidthPx) }

    Column(
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                val r = cornerState.value.toPx()
                val cr = CornerRadius(r, r)
                drawRoundRect(color = bgColorState.value, cornerRadius = cr)
                if (pressed) {
                    val half = borderWidthPx * 0.5f
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(half, half),
                        size = Size(size.width - borderWidthPx, size.height - borderWidthPx),
                        cornerRadius = CornerRadius((r - half).coerceAtLeast(0f)),
                        style = borderStroke
                    )
                }
            }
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
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (pressed) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = if (pressed) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AuxMouseButton(
    label: String,
    onPressChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val currentCallback by rememberUpdatedState(onPressChanged)
    val scaleState = animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "auxScale"
    )
    val cornerState = animateDpAsState(
        targetValue = if (pressed) 12.dp else 18.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "auxCorner"
    )
    val bgColorState = animateColorAsState(
        if (pressed) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        label = "auxBg"
    )
    val borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
    val borderWidthPx = with(LocalDensity.current) { 1.5.dp.toPx() }
    val borderStroke = remember(borderWidthPx) { Stroke(width = borderWidthPx) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                val r = cornerState.value.toPx()
                val cr = CornerRadius(r, r)
                drawRoundRect(color = bgColorState.value, cornerRadius = cr)
                if (pressed) {
                    val half = borderWidthPx * 0.5f
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(half, half),
                        size = Size(size.width - borderWidthPx, size.height - borderWidthPx),
                        cornerRadius = CornerRadius((r - half).coerceAtLeast(0f)),
                        style = borderStroke
                    )
                }
            }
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
            }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (pressed) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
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
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val stepPx = remember(density) { with(density) { 14.dp.toPx() } }
    val notchSpacingPx = remember(density) { with(density) { 16.dp.toPx() } }
    var wheelPhasePx by remember { mutableFloatStateOf(0f) }
    var active by remember { mutableStateOf(false) }
    var flingJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose { flingJob?.cancel() }
    }

    val notchBaseColor = MaterialTheme.colorScheme.onSurfaceVariant
    val notchActiveColor = MaterialTheme.colorScheme.primary

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(37.dp))
            .semantics { contentDescription = "Scroll wheel" }
            .pointerInput(stepPx, notchSpacingPx) {
                awaitEachGesture {
                    val down = awaitPointerEvent()
                    val first = down.changes.firstOrNull { it.pressed } ?: return@awaitEachGesture
                    // Grabbing a spinning wheel catches it immediately
                    flingJob?.cancel()
                    flingJob = null
                    first.consume()
                    active = true
                    var lastY = first.position.y
                    var lastTimeMs = first.uptimeMillis
                    var lastMoveTimeMs = lastTimeMs
                    var smoothedVy = 0f
                    var accumY = 0f
                    var totalMove = 0f

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) {
                            lastTimeMs = change.uptimeMillis
                            break
                        }
                        val dy = change.position.y - lastY
                        val dtMs = (change.uptimeMillis - lastTimeMs).coerceAtLeast(1L)
                        lastY = change.position.y
                        lastTimeMs = change.uptimeMillis
                        totalMove += abs(dy)
                        if (abs(dy) > 0.05f) {
                            smoothedVy = ScrollFlingPhysics.smoothVelocity(smoothedVy, dy / dtMs)
                            lastMoveTimeMs = lastTimeMs
                        } else if (lastTimeMs - lastMoveTimeMs > ScrollFlingPhysics.STALE_PAUSE_MS) {
                            smoothedVy = 0f
                        }
                        // Wrap cleanly modulo notchSpacingPx so wheel notches NEVER visually snap/jump
                        wheelPhasePx = ((wheelPhasePx + dy) % notchSpacingPx + notchSpacingPx) % notchSpacingPx
                        // Invert Mouse Mode's default wheel sign relative to Trackpad so physical wheel direction matches expectations
                        val sign = if (currentNatural) -1f else 1f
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

                    if (totalMove < 12f) {
                        active = false
                        currentOnMiddleClick(true)
                        currentOnMiddleClick(false)
                    } else {
                        val idleMs = (lastTimeMs - lastMoveTimeMs).coerceAtLeast(0L)
                        val initialVy = ScrollFlingPhysics.boostedReleaseVelocity(smoothedVy, idleMs)
                        if (initialVy != 0f) {
                            flingJob = scope.launch {
                                var vy = initialVy
                                var flingAccum = 0f
                                var lastNs = System.nanoTime()
                                while (isActive && vy != 0f) {
                                    delay(16L)
                                    val nowNs = System.nanoTime()
                                    val dtMs = ((nowNs - lastNs) / 1_000_000f).coerceIn(4f, 40f)
                                    lastNs = nowNs
                                    val stepDy = vy * dtMs
                                    wheelPhasePx = ((wheelPhasePx + stepDy) % notchSpacingPx + notchSpacingPx) % notchSpacingPx
                                    val sign = if (currentNatural) -1f else 1f
                                    flingAccum += stepDy * sign
                                    var notches = 0
                                    while (abs(flingAccum) >= stepPx) {
                                        notches += if (flingAccum > 0f) 1 else -1
                                        flingAccum -= if (flingAccum > 0f) stepPx else -stepPx
                                    }
                                    if (notches != 0) {
                                        currentOnScroll(notches)
                                    }
                                    vy = ScrollFlingPhysics.stepVelocity(vy, dtMs)
                                }
                                active = false
                            }
                        } else {
                            active = false
                        }
                    }
                }
            },
        color = if (active) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        tonalElevation = if (active) 4.dp else 2.dp,
        shape = RoundedCornerShape(37.dp),
        border = if (active) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val spacing = notchSpacingPx
                    val notchHeight = 3.2.dp.toPx()
                    val horizontalPadding = 16.dp.toPx()
                    val width = (size.width - horizontalPadding * 2).coerceAtLeast(8f)
                    val corner = CornerRadius(notchHeight / 2f, notchHeight / 2f)
                    val rectSize = Size(width, notchHeight)

                    onDrawBehind {
                        val halfH = size.height / 2f
                        var y = wheelPhasePx - spacing
                        while (y < size.height + spacing) {
                            val centerDist = abs(y - halfH) / halfH
                            val emphasis = (1f - centerDist * 0.78f).coerceIn(0.16f, 1f)
                            val color = if (active && centerDist < 0.35f) {
                                notchActiveColor.copy(alpha = emphasis)
                            } else {
                                notchBaseColor.copy(alpha = emphasis * 0.72f)
                            }
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(horizontalPadding, y),
                                size = rectSize,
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
private fun MotionStatusRail(
    visible: Boolean,
    progress: Float?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.height(4.dp),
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
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            if (progress == null) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                )
            } else {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                )
            }
        }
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
    val bgColorState = animateColorAsState(
        when {
            !enabled -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.4f)
            active -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        label = "clutchBg"
    )
    val cornerPx = with(LocalDensity.current) { 18.dp.toPx() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .drawBehind {
                drawRoundRect(
                    color = bgColorState.value,
                    cornerRadius = CornerRadius(cornerPx, cornerPx)
                )
            }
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
            }
    ) {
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

@Preview(name = "Mouse Phone Dark", device = Devices.PHONE, showBackground = true)
@Preview(name = "Mouse Foldable Dark", device = Devices.FOLDABLE, showBackground = true)
@Preview(name = "Mouse Tablet Dark", device = Devices.TABLET, showBackground = true)
@Composable
private fun MouseScreenFormFactorPreview() {
    PolygamouseTheme(darkTheme = true, dynamicColor = false) {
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

@Preview(name = "Mouse Phone Light", device = Devices.PHONE, showBackground = true)
@Composable
private fun MouseScreenLightPreview() {
    PolygamouseTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            MouseScreen(
                trackingMode = MouseTrackingMode.SURFACE,
                surfaceDiagnostics = SurfaceDiagnostics(state = SurfaceCalibrationState.CALIBRATED),
                dpi = 1200,
                accelerationEnabled = true,
                naturalScroll = true,
                hasGyroscope = true,
                hasMotionSensor = true,
                isCalibrating = false,
                motionActive = true,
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
