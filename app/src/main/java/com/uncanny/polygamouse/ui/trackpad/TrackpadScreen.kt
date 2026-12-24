package com.uncanny.polygamouse.ui.trackpad

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.uncanny.polygamouse.domain.gesture.GestureEvent
import com.uncanny.polygamouse.domain.gesture.MultiTouchGestureEngine
import com.uncanny.polygamouse.domain.gesture.TouchPoint
import com.uncanny.polygamouse.domain.model.GestureAction
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.MouseButtons
import com.uncanny.polygamouse.domain.model.TrackpadGestureConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

private data class ActiveFingerDot(val id: Long, val x: Float, val y: Float)

/**
 * Full-surface edge-to-edge Multi-Touch Trackpad supporting 1 through 5 simultaneous fingers
 * with draw-phase-only contact feedback (zero recomposition in pointer move loops).
 */
@Composable
fun TrackpadSurface(
    sensitivity: Float,
    naturalScroll: Boolean,
    hostOs: HostOs,
    gestureConfig: TrackpadGestureConfig,
    isConnected: Boolean,
    showClickBar: Boolean,
    onMove: (Float, Float) -> Unit,
    onScroll: (Int, Int) -> Unit,
    onButtonState: (Int, Boolean) -> Unit,
    onClick: (Int) -> Unit,
    onGestureAction: (GestureAction) -> Unit,
    onHapticClickDown: () -> Unit,
    onHapticClickRelease: () -> Unit,
    onHapticSecondaryClick: () -> Unit,
    onHapticScrollTick: () -> Unit,
    onHapticGestureCommit: () -> Unit,
    onHapticDragToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnScroll by rememberUpdatedState(onScroll)
    val currentOnButtonState by rememberUpdatedState(onButtonState)
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnGestureAction by rememberUpdatedState(onGestureAction)
    val currentOnHapticClickDown by rememberUpdatedState(onHapticClickDown)
    val currentOnHapticClickRelease by rememberUpdatedState(onHapticClickRelease)
    val currentOnHapticSecondaryClick by rememberUpdatedState(onHapticSecondaryClick)
    val currentOnHapticScrollTick by rememberUpdatedState(onHapticScrollTick)
    val currentOnHapticGestureCommit by rememberUpdatedState(onHapticGestureCommit)
    val currentOnHapticDragToggle by rememberUpdatedState(onHapticDragToggle)

    val scope = rememberCoroutineScope()
    var activeGestureBadge by remember { mutableStateOf<String?>(null) }
    var badgeClearJob by remember { mutableStateOf<Job?>(null) }
    var flingJob by remember { mutableStateOf<Job?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var currentFingerCount by remember { mutableIntStateOf(0) }

    // Draw-phase read-only list of finger contacts so pointer moves never recompose the tree
    val fingerDots = remember { mutableStateListOf<ActiveFingerDot>() }

    fun showBadge(label: String) {
        activeGestureBadge = label
        badgeClearJob?.cancel()
        badgeClearJob = scope.launch {
            delay(950L)
            activeGestureBadge = null
        }
    }

    val engine = remember {
        MultiTouchGestureEngine { event ->
            when (event) {
                is GestureEvent.Move -> currentOnMove(event.dx, event.dy)
                is GestureEvent.Scroll -> {
                    currentOnScroll(event.wheelY, event.panX)
                    currentOnHapticScrollTick()
                }
                is GestureEvent.ButtonState -> currentOnButtonState(event.buttonMask, event.pressed)
                is GestureEvent.Click -> {
                    if (event.buttonMask == MouseButtons.RIGHT) {
                        currentOnHapticSecondaryClick()
                    } else {
                        currentOnHapticClickDown()
                    }
                    currentOnClick(event.buttonMask)
                }
                is GestureEvent.TriggerAction -> {
                    currentOnHapticGestureCommit()
                    currentOnGestureAction(event.action)
                    showBadge(event.label)
                }
                is GestureEvent.DragModeChanged -> {
                    isDragging = event.active
                    currentOnHapticDragToggle(event.active)
                }
            }
        }
    }

    LaunchedEffect(sensitivity, naturalScroll, gestureConfig) {
        engine.sensitivity = sensitivity
        engine.naturalScroll = naturalScroll
        engine.gestureConfig = gestureConfig
    }

    DisposableEffect(Unit) {
        onDispose {
            flingJob?.cancel()
            badgeClearJob?.cancel()
            engine.reset()
        }
    }

    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val gridDotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
    val touchGlowColor = if (isDragging) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.primary
    }
    val borderColor = if (isDragging) {
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(if (compact) 22.dp else 30.dp))
                .semantics { contentDescription = "Multi-touch trackpad surface" },
            color = surfaceColor,
            shape = RoundedCornerShape(if (compact) 22.dp else 30.dp),
            border = BorderStroke(if (isDragging) 2.dp else 1.dp, borderColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val stepPx = 28.dp.toPx()
                        val dotRadius = 1.35.dp.toPx()
                        val glowRadius = 52.dp.toPx()
                        val coreRadius = 12.dp.toPx()

                        onDrawBehind {
                            // Subtle precision matrix dots
                            var y = stepPx * 0.6f
                            while (y < size.height) {
                                var x = stepPx * 0.6f
                                while (x < size.width) {
                                    drawCircle(
                                        color = gridDotColor,
                                        radius = dotRadius,
                                        center = Offset(x, y)
                                    )
                                    x += stepPx
                                }
                                y += stepPx
                            }

                            // Active finger contact glows (read strictly in draw phase)
                            for (i in 0 until fingerDots.size) {
                                val dot = fingerDots[i]
                                val center = Offset(dot.x, dot.y)
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            touchGlowColor.copy(alpha = 0.34f),
                                            touchGlowColor.copy(alpha = 0.08f),
                                            Color.Transparent
                                        ),
                                        center = center,
                                        radius = glowRadius
                                    ),
                                    radius = glowRadius,
                                    center = center
                                )
                                drawCircle(
                                    color = touchGlowColor.copy(alpha = 0.65f),
                                    radius = coreRadius,
                                    center = center
                                )
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            flingJob?.cancel()
                            var hadTwoFingerScroll = false
                            val activePoints = ArrayList<TouchPoint>(5)

                            do {
                                val event = awaitPointerEvent()
                                val timestamp = event.changes.firstOrNull()?.uptimeMillis
                                    ?: System.currentTimeMillis()
                                activePoints.clear()
                                fingerDots.clear()
                                for (change in event.changes) {
                                    if (change.pressed) {
                                        activePoints.add(
                                            TouchPoint(
                                                id = change.id.value,
                                                x = change.position.x,
                                                y = change.position.y
                                            )
                                        )
                                        fingerDots.add(
                                            ActiveFingerDot(
                                                id = change.id.value,
                                                x = change.position.x,
                                                y = change.position.y
                                            )
                                        )
                                        change.consume()
                                    }
                                }
                                currentFingerCount = activePoints.size
                                if (activePoints.size == 2) {
                                    hadTwoFingerScroll = true
                                }
                                engine.onTouchFrame(activePoints, timestamp)
                            } while (activePoints.isNotEmpty())

                            fingerDots.clear()
                            currentFingerCount = 0

                            // Inertial 2-finger fling decay
                            if (hadTwoFingerScroll) {
                                val (vxInit, vyInit) = engine.lastScrollVelocity()
                                if (abs(vxInit) > 0.35f || abs(vyInit) > 0.35f) {
                                    flingJob = scope.launch {
                                        var vx = vxInit
                                        var vy = vyInit
                                        var accX = 0f
                                        var accY = 0f
                                        while (isActive && (abs(vx) > 0.08f || abs(vy) > 0.08f)) {
                                            delay(16L)
                                            accX += vx * 16f
                                            accY += vy * 16f
                                            var wheel = 0
                                            var pan = 0
                                            while (abs(accY) >= MultiTouchGestureEngine.SCROLL_STEP_PX) {
                                                wheel += if (accY > 0f) 1 else -1
                                                accY -= if (accY > 0f) {
                                                    MultiTouchGestureEngine.SCROLL_STEP_PX
                                                } else {
                                                    -MultiTouchGestureEngine.SCROLL_STEP_PX
                                                }
                                            }
                                            while (abs(accX) >= MultiTouchGestureEngine.SCROLL_STEP_PX) {
                                                pan += if (accX > 0f) -1 else 1
                                                accX -= if (accX > 0f) {
                                                    MultiTouchGestureEngine.SCROLL_STEP_PX
                                                } else {
                                                    -MultiTouchGestureEngine.SCROLL_STEP_PX
                                                }
                                            }
                                            if (wheel != 0 || pan != 0) {
                                                currentOnScroll(wheel, pan)
                                            }
                                            vx *= 0.88f
                                            vy *= 0.88f
                                        }
                                    }
                                }
                            }
                        }
                    }
            ) {
                // Minimal unobtrusive center hint when idle
                if (!compact && currentFingerCount == 0 && activeGestureBadge == null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (isConnected) "${hostOs.label} Trackpad" else "Multi-Touch Trackpad",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.52f)
                        )
                        Text(
                            text = "1F move · 2F scroll/pinch · 3–5F gestures",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.36f)
                        )
                    }
                }

                // Live finger count indicator pill
                if (currentFingerCount > 1) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.88f),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = if (isDragging) "Drag Lock" else "${currentFingerCount}F Gesture",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }

                // Gesture commit confirmation pill
                androidx.compose.animation.AnimatedVisibility(
                    visible = activeGestureBadge != null,
                    enter = fadeIn() + scaleIn(initialScale = 0.86f),
                    exit = fadeOut() + scaleOut(targetScale = 0.92f),
                    modifier = Modifier
                        .align(Alignment.Center)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(50),
                        tonalElevation = 6.dp
                    ) {
                        Text(
                            text = activeGestureBadge.orEmpty(),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        if (showClickBar) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 880.dp)
                        .fillMaxWidth()
                        .height(if (compact) 46.dp else 64.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TrackpadClickButton(
                        label = "Left Click",
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onPressChanged = { pressed ->
                            if (pressed) {
                                currentOnHapticClickDown()
                            } else {
                                currentOnHapticClickRelease()
                            }
                            currentOnButtonState(MouseButtons.LEFT, pressed)
                        }
                    )
                    TrackpadClickButton(
                        label = "Right Click",
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onPressChanged = { pressed ->
                            if (pressed) {
                                currentOnHapticSecondaryClick()
                            } else {
                                currentOnHapticClickRelease()
                            }
                            currentOnButtonState(MouseButtons.RIGHT, pressed)
                        }
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(0.dp))
        }
    }
}

@Composable
private fun TrackpadClickButton(
    label: String,
    onPressChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val currentCallback by rememberUpdatedState(onPressChanged)
    val corner by animateDpAsState(if (pressed) 14.dp else 22.dp, label = "tpClickCorner")
    val bgColor by animateColorAsState(
        if (pressed) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        label = "tpClickBg"
    )

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val event = awaitPointerEvent()
                    if (event.changes.any { it.pressed }) {
                        pressed = true
                        currentCallback(true)
                        event.changes.forEach { it.consume() }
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
            width = if (pressed) 1.5.dp else 1.dp,
            color = if (pressed) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            }
        )
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (pressed) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}
