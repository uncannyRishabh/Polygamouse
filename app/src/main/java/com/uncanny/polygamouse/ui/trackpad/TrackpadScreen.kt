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
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.uncanny.polygamouse.domain.gesture.GestureEvent
import com.uncanny.polygamouse.domain.gesture.MultiTouchGestureEngine
import com.uncanny.polygamouse.domain.gesture.ScrollFlingPhysics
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

private const val MAX_TRACKED_FINGERS = 5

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
    val currentOnHapticGestureCommit by rememberUpdatedState(onHapticGestureCommit)
    val currentOnHapticDragToggle by rememberUpdatedState(onHapticDragToggle)

    val scope = rememberCoroutineScope()
    var activeGestureBadge by remember { mutableStateOf<String?>(null) }
    var badgeClearJob by remember { mutableStateOf<Job?>(null) }
    var flingJob by remember { mutableStateOf<Job?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var currentFingerCount by remember { mutableIntStateOf(0) }

    // Preallocated primitive coordinates + single revision tick read strictly in draw phase
    // (zero heap allocations and exactly 1 draw-only invalidation per 120Hz touch frame)
    val fingerCoords = remember { FloatArray(MAX_TRACKED_FINGERS * 2) }
    var activeDotCount by remember { mutableIntStateOf(0) }
    var dotRevision by remember { mutableIntStateOf(0) }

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
                        val dotDiameter = 2.7.dp.toPx()
                        val glowRadius = 52.dp.toPx()
                        val coreRadius = 12.dp.toPx()

                        // Precompute matrix dot coordinates once per size change for a single drawPoints call
                        val gridPoints = ArrayList<Offset>()
                        var gy = stepPx * 0.6f
                        while (gy < size.height) {
                            var gx = stepPx * 0.6f
                            while (gx < size.width) {
                                gridPoints.add(Offset(gx, gy))
                                gx += stepPx
                            }
                            gy += stepPx
                        }

                        // Cache radial glow brush once at origin (avoid per-frame List + Shader allocation)
                        val glowBrush = Brush.radialGradient(
                            colors = listOf(
                                touchGlowColor.copy(alpha = 0.34f),
                                touchGlowColor.copy(alpha = 0.08f),
                                Color.Transparent
                            ),
                            center = Offset.Zero,
                            radius = glowRadius
                        )
                        val coreColor = touchGlowColor.copy(alpha = 0.65f)

                        onDrawBehind {
                            // Single batched GPU call for all background precision dots
                            if (gridPoints.isNotEmpty()) {
                                drawPoints(
                                    points = gridPoints,
                                    pointMode = PointMode.Points,
                                    color = gridDotColor,
                                    strokeWidth = dotDiameter,
                                    cap = StrokeCap.Round
                                )
                            }

                            // Observe single revision tick strictly in draw phase
                            @Suppress("UNUSED_EXPRESSION")
                            dotRevision
                            val count = activeDotCount
                            for (i in 0 until count) {
                                val x = fingerCoords[i * 2]
                                val y = fingerCoords[i * 2 + 1]
                                translate(left = x, top = y) {
                                    drawCircle(
                                        brush = glowBrush,
                                        radius = glowRadius,
                                        center = Offset.Zero
                                    )
                                    drawCircle(
                                        color = coreColor,
                                        radius = coreRadius,
                                        center = Offset.Zero
                                    )
                                }
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            var hadTwoFingerScroll = false
                            var cancelledFlingForGesture = false
                            val activePoints = ArrayList<TouchPoint>(MAX_TRACKED_FINGERS)

                            do {
                                val event = awaitPointerEvent()
                                val changes = event.changes
                                val timestamp = changes.firstOrNull()?.uptimeMillis
                                    ?: System.currentTimeMillis()
                                activePoints.clear()
                                var dotIdx = 0
                                for (i in changes.indices) {
                                    val change = changes[i]
                                    if (change.pressed) {
                                        val px = change.position.x
                                        val py = change.position.y
                                        activePoints.add(
                                            TouchPoint(
                                                id = change.id.value,
                                                x = px,
                                                y = py
                                            )
                                        )
                                        if (dotIdx < MAX_TRACKED_FINGERS) {
                                            fingerCoords[dotIdx * 2] = px
                                            fingerCoords[dotIdx * 2 + 1] = py
                                            dotIdx++
                                        }
                                        change.consume()
                                    }
                                }
                                if (activePoints.isNotEmpty() && !cancelledFlingForGesture) {
                                    flingJob?.cancel()
                                    flingJob = null
                                    cancelledFlingForGesture = true
                                }
                                activeDotCount = dotIdx
                                dotRevision++
                                if (currentFingerCount != activePoints.size) {
                                    currentFingerCount = activePoints.size
                                }
                                if (activePoints.size == 2) {
                                    hadTwoFingerScroll = true
                                }
                                engine.onTouchFrame(activePoints, timestamp)
                            } while (activePoints.isNotEmpty())

                            activeDotCount = 0
                            dotRevision++
                            if (currentFingerCount != 0) {
                                currentFingerCount = 0
                            }

                            // Weighted two-phase inertial 2-finger fling (free-spin coast -> crisp detent)
                            if (hadTwoFingerScroll) {
                                val (vxRaw, vyRaw) = engine.lastScrollVelocity()
                                val vxBoosted = ScrollFlingPhysics.boostedReleaseVelocity(vxRaw)
                                val vyBoosted = ScrollFlingPhysics.boostedReleaseVelocity(vyRaw)
                                if (vxBoosted != 0f || vyBoosted != 0f) {
                                    flingJob = scope.launch {
                                        var vx = vxBoosted
                                        var vy = vyBoosted
                                        var accX = 0f
                                        var accY = 0f
                                        var lastNs = System.nanoTime()
                                        while (isActive && (vx != 0f || vy != 0f)) {
                                            delay(16L)
                                            val nowNs = System.nanoTime()
                                            val dtMs = ((nowNs - lastNs) / 1_000_000f).coerceIn(4f, 40f)
                                            lastNs = nowNs
                                            accX += vx * dtMs
                                            accY += vy * dtMs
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
                                            vx = ScrollFlingPhysics.stepVelocity(vx, dtMs)
                                            vy = ScrollFlingPhysics.stepVelocity(vy, dtMs)
                                        }
                                    }
                                }
                            }
                        }
                    }
            ) {
                // Clear, high-contrast center hint when idle
                if (!compact && currentFingerCount == 0 && activeGestureBadge == null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isConnected) "${hostOs.label} Trackpad" else "Multi-Touch Trackpad",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                        )
                        Text(
                            text = "1F move · 2F scroll/pinch · 3–5F gestures",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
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
                        .height(if (compact) 40.dp else 64.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TrackpadClickButton(
                        label = "Left Click",
                        isLeading = true,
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
                        isLeading = false,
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TrackpadClickButton(
    label: String,
    isLeading: Boolean,
    onPressChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val currentCallback by rememberUpdatedState(onPressChanged)
    val outerCornerState = animateDpAsState(
        targetValue = if (pressed) 16.dp else 28.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "tpOuterCorner"
    )
    val innerCornerState = animateDpAsState(
        targetValue = if (pressed) 16.dp else 10.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "tpInnerCorner"
    )
    val scaleState = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "tpClickScale"
    )
    val bgColorState = animateColorAsState(
        if (pressed) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "tpClickBg"
    )
    val borderColor = MaterialTheme.colorScheme.primary
    val borderStrokePx = with(androidx.compose.ui.platform.LocalDensity.current) { 1.5.dp.toPx() }
    val borderStroke = remember(borderStrokePx) { Stroke(width = borderStrokePx) }
    val shapePath = remember { Path() }

    // Draw-phase animated shape/color + layer-phase scale: zero recompositions during press/release
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                val outerPx = outerCornerState.value.toPx()
                val innerPx = innerCornerState.value.toPx()
                val halfStroke = if (pressed) borderStrokePx * 0.5f else 0f
                val leftR = CornerRadius(if (isLeading) outerPx else innerPx)
                val rightR = CornerRadius(if (isLeading) innerPx else outerPx)
                shapePath.rewind()
                shapePath.addRoundRect(
                    RoundRect(
                        left = halfStroke,
                        top = halfStroke,
                        right = size.width - halfStroke,
                        bottom = size.height - halfStroke,
                        topLeftCornerRadius = leftR,
                        bottomLeftCornerRadius = leftR,
                        topRightCornerRadius = rightR,
                        bottomRightCornerRadius = rightR
                    )
                )
                drawPath(path = shapePath, color = bgColorState.value)
                if (pressed) {
                    drawPath(
                        path = shapePath,
                        color = borderColor,
                        style = borderStroke
                    )
                }
            }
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
            }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (pressed) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
    }
}
