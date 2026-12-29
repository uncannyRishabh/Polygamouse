package com.uncanny.polygamouse.domain.gesture

import com.uncanny.polygamouse.domain.model.GestureAction
import com.uncanny.polygamouse.domain.model.MouseButtons
import com.uncanny.polygamouse.domain.model.TrackpadGestureConfig
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

data class TouchPoint(
    val id: Long,
    val x: Float,
    val y: Float
)

sealed interface GestureEvent {
    data class Move(val dx: Float, val dy: Float) : GestureEvent
    data class Scroll(val wheelY: Int, val panX: Int) : GestureEvent
    data class ButtonState(val buttonMask: Int, val pressed: Boolean) : GestureEvent
    data class Click(val buttonMask: Int) : GestureEvent
    data class TriggerAction(val action: GestureAction, val label: String) : GestureEvent
    data class DragModeChanged(val active: Boolean) : GestureEvent
}

/**
 * Pure Kotlin 1-to-5 finger multi-touch gesture state machine mirroring macOS Trackpad ergonomics.
 * Emits zero-allocation-friendly [GestureEvent]s for cursor move, inertial scroll,
 * pinch-to-zoom, tap-to-drag, optional 3-finger drag, and 3/4/5-finger workspace gestures.
 */
class MultiTouchGestureEngine(
    private val onEvent: (GestureEvent) -> Unit
) {
    var sensitivity: Float = 1.0f
    var naturalScroll: Boolean = true
    var gestureConfig: TrackpadGestureConfig = TrackpadGestureConfig()

    private var activeCount: Int = 0
    private var maxFingerCount: Int = 0
    private var gestureStartTimeMs: Long = 0L
    private var lastTouchUpTimeMs: Long = -10_000L
    private var lastTwoFingerTapTimeMs: Long = -10_000L

    private var prevCentroidX: Float = 0f
    private var prevCentroidY: Float = 0f
    private var startCentroidX: Float = 0f
    private var startCentroidY: Float = 0f

    private var prevSpan: Float = 0f
    private var startSpan: Float = 0f

    private var totalMoveDistance: Float = 0f
    private var gestureCommitted: Boolean = false
    private var isTapDragging: Boolean = false
    private var isThreeFingerDragging: Boolean = false

    private var scrollAccumX: Float = 0f
    private var scrollAccumY: Float = 0f
    private var zoomAccum: Float = 0f

    // Fixed-size 2-finger velocity ring buffer (zero-allocation, immune to 2->1->0 lift peels & slow last frame)
    private val scrollSampleTs = LongArray(SCROLL_VELOCITY_SAMPLES)
    private val scrollSampleDt = LongArray(SCROLL_VELOCITY_SAMPLES)
    private val scrollSampleDx = FloatArray(SCROLL_VELOCITY_SAMPLES)
    private val scrollSampleDy = FloatArray(SCROLL_VELOCITY_SAMPLES)
    private var scrollSampleHead: Int = 0
    private var scrollSampleCount: Int = 0
    private var lastScrollMoveMs: Long = 0L
    private var lastUpdateTimeMs: Long = 0L

    private fun clearScrollSamples() {
        scrollSampleHead = 0
        scrollSampleCount = 0
        lastScrollMoveMs = 0L
    }

    fun onTouchFrame(points: List<TouchPoint>, timestampMs: Long) {
        val count = points.size
        if (count == 0) {
            handleAllFingersUp(timestampMs)
            return
        }

        val (cx, cy) = computeCentroid(points)
        val span = if (count >= 2) computeAverageSpan(points, cx, cy) else 0f

        if (activeCount == 0) {
            // New gesture sequence begins
            activeCount = count
            maxFingerCount = count
            gestureStartTimeMs = timestampMs
            lastUpdateTimeMs = timestampMs
            prevCentroidX = cx
            prevCentroidY = cy
            startCentroidX = cx
            startCentroidY = cy
            prevSpan = span
            startSpan = span
            totalMoveDistance = 0f
            gestureCommitted = false
            scrollAccumX = 0f
            scrollAccumY = 0f
            zoomAccum = 0f
            clearScrollSamples()

            // Check tap-and-drag initiation: second touch down soon after a 1-finger tap
            if (count == 1 && timestampMs - lastTouchUpTimeMs <= DOUBLE_TAP_WINDOW_MS) {
                isTapDragging = true
                onEvent(GestureEvent.ButtonState(MouseButtons.LEFT, pressed = true))
                onEvent(GestureEvent.DragModeChanged(active = true))
            }
            return
        }

        if (count != activeCount) {
            // Finger count changed mid-gesture: re-anchor centroid/span to prevent cursor jump
            activeCount = count
            if (count > maxFingerCount) {
                maxFingerCount = count
            }
            prevCentroidX = cx
            prevCentroidY = cy
            startCentroidX = cx
            startCentroidY = cy
            prevSpan = span
            startSpan = span
            lastUpdateTimeMs = timestampMs

            // Release tap-drag if additional fingers landed
            if (count > 1 && isTapDragging) {
                isTapDragging = false
                onEvent(GestureEvent.ButtonState(MouseButtons.LEFT, pressed = false))
                onEvent(GestureEvent.DragModeChanged(active = false))
            }
            // Start 3-finger drag if enabled and 3 fingers are now active
            if (count == 3 && gestureConfig.threeFingerDrag && !isThreeFingerDragging) {
                isThreeFingerDragging = true
                onEvent(GestureEvent.ButtonState(MouseButtons.LEFT, pressed = true))
                onEvent(GestureEvent.DragModeChanged(active = true))
            } else if (count != 3 && isThreeFingerDragging) {
                isThreeFingerDragging = false
                onEvent(GestureEvent.ButtonState(MouseButtons.LEFT, pressed = false))
                onEvent(GestureEvent.DragModeChanged(active = false))
            }
            return
        }

        val dx = cx - prevCentroidX
        val dy = cy - prevCentroidY
        val dSpan = span - prevSpan
        val dtMs = (timestampMs - lastUpdateTimeMs).coerceAtLeast(1L)
        val stepDist = hypot(dx, dy)
        totalMoveDistance += stepDist

        if (count == 2) {
            if (stepDist > 0.05f) {
                scrollSampleTs[scrollSampleHead] = timestampMs
                scrollSampleDt[scrollSampleHead] = dtMs
                scrollSampleDx[scrollSampleHead] = dx
                scrollSampleDy[scrollSampleHead] = dy
                scrollSampleHead = (scrollSampleHead + 1) % SCROLL_VELOCITY_SAMPLES
                if (scrollSampleCount < SCROLL_VELOCITY_SAMPLES) scrollSampleCount++
                lastScrollMoveMs = timestampMs
            } else if (lastScrollMoveMs > 0L && timestampMs - lastScrollMoveMs > ScrollFlingPhysics.STALE_PAUSE_MS) {
                clearScrollSamples()
            }
        }
        prevCentroidX = cx
        prevCentroidY = cy
        prevSpan = span
        lastUpdateTimeMs = timestampMs

        when (count) {
            1 -> {
                if (stepDist > 0.01f) {
                    val accelerated = applyPointerAcceleration(dx, dy, dtMs, sensitivity)
                    onEvent(GestureEvent.Move(accelerated.first, accelerated.second))
                }
            }

            2 -> {
                handleTwoFingerMove(dx, dy, dSpan)
            }

            3 -> {
                if (gestureConfig.threeFingerDrag) {
                    if (!isThreeFingerDragging) {
                        isThreeFingerDragging = true
                        onEvent(GestureEvent.ButtonState(MouseButtons.LEFT, pressed = true))
                        onEvent(GestureEvent.DragModeChanged(active = true))
                    }
                    val accelerated = applyPointerAcceleration(dx, dy, dtMs, sensitivity)
                    onEvent(GestureEvent.Move(accelerated.first, accelerated.second))
                } else if (!gestureCommitted) {
                    evaluateThreeOrFourFingerSwipe(
                        fingers = 3,
                        totalDx = cx - startCentroidX,
                        totalDy = cy - startCentroidY
                    )
                }
            }

            4 -> {
                if (!gestureCommitted) {
                    val totalSpanDelta = span - startSpan
                    val totalDx = cx - startCentroidX
                    val totalDy = cy - startCentroidY
                    if (!evaluatePinchSpread(fingers = 4, totalSpanDelta = totalSpanDelta)) {
                        evaluateThreeOrFourFingerSwipe(
                            fingers = 4,
                            totalDx = totalDx,
                            totalDy = totalDy
                        )
                    }
                }
            }

            else -> {
                if (!gestureCommitted) {
                    evaluatePinchSpread(fingers = 5, totalSpanDelta = span - startSpan)
                }
            }
        }
    }

    private fun handleTwoFingerMove(dx: Float, dy: Float, dSpan: Float) {
        // Pinch-to-zoom detection (require deliberate span dominance so fast 2F flicks never hijack into zoom)
        val absSpan = abs(dSpan)
        val absMove = hypot(dx, dy)
        if (absSpan > 4.0f && absSpan > absMove * 1.15f) {
            zoomAccum += dSpan
            if (zoomAccum >= PINCH_ZOOM_STEP_PX) {
                zoomAccum -= PINCH_ZOOM_STEP_PX
                clearScrollSamples()
                onEvent(GestureEvent.TriggerAction(GestureAction.ZOOM_IN, "Zoom In"))
                gestureCommitted = true
            } else if (zoomAccum <= -PINCH_ZOOM_STEP_PX) {
                zoomAccum += PINCH_ZOOM_STEP_PX
                clearScrollSamples()
                onEvent(GestureEvent.TriggerAction(GestureAction.ZOOM_OUT, "Zoom Out"))
                gestureCommitted = true
            }
            return
        }

        // Smooth 2-finger scrolling (horizontal + vertical)
        val sign = if (naturalScroll) 1f else -1f
        scrollAccumY += dy * sign
        scrollAccumX += dx * sign

        var wheelY = 0
        var panX = 0
        while (abs(scrollAccumY) >= SCROLL_STEP_PX) {
            wheelY += if (scrollAccumY > 0f) 1 else -1
            scrollAccumY -= if (scrollAccumY > 0f) SCROLL_STEP_PX else -SCROLL_STEP_PX
        }
        while (abs(scrollAccumX) >= SCROLL_STEP_PX) {
            panX += if (scrollAccumX > 0f) -1 else 1
            scrollAccumX -= if (scrollAccumX > 0f) SCROLL_STEP_PX else -SCROLL_STEP_PX
        }
        if (wheelY != 0 || panX != 0) {
            gestureCommitted = true
            onEvent(GestureEvent.Scroll(wheelY = wheelY, panX = panX))
        }
    }

    private fun evaluateThreeOrFourFingerSwipe(fingers: Int, totalDx: Float, totalDy: Float) {
        val absX = abs(totalDx)
        val absY = abs(totalDy)
        if (absX < SWIPE_THRESHOLD_PX && absY < SWIPE_THRESHOLD_PX) return

        val action = if (absY >= absX) {
            if (totalDy < 0f) {
                if (fingers == 3) gestureConfig.threeFingerUp else gestureConfig.fourFingerDown
            } else {
                if (fingers == 3) gestureConfig.threeFingerDown else gestureConfig.fourFingerUp
            }
        } else {
            if (totalDx < 0f) {
                if (fingers == 3) gestureConfig.threeFingerLeft else gestureConfig.fourFingerRight
            } else {
                if (fingers == 3) gestureConfig.threeFingerRight else gestureConfig.fourFingerLeft
            }
        }

        if (action != GestureAction.NONE) {
            gestureCommitted = true
            onEvent(GestureEvent.TriggerAction(action, action.label))
        }
    }

    private fun evaluatePinchSpread(fingers: Int, totalSpanDelta: Float): Boolean {
        if (abs(totalSpanDelta) < PINCH_GESTURE_THRESHOLD_PX) return false
        val action = if (totalSpanDelta < 0f) {
            if (fingers == 4) gestureConfig.fourFingerPinchIn else gestureConfig.fiveFingerPinchIn
        } else {
            if (fingers == 4) gestureConfig.fourFingerSpread else gestureConfig.fiveFingerSpread
        }
        if (action != GestureAction.NONE) {
            gestureCommitted = true
            onEvent(GestureEvent.TriggerAction(action, action.label))
            return true
        }
        return false
    }

    private fun handleAllFingersUp(timestampMs: Long) {
        val durationMs = timestampMs - gestureStartTimeMs
        val wasTap = durationMs <= TAP_MAX_DURATION_MS && totalMoveDistance <= TAP_MAX_SLOP_PX

        if (isTapDragging) {
            isTapDragging = false
            onEvent(GestureEvent.ButtonState(MouseButtons.LEFT, pressed = false))
            onEvent(GestureEvent.DragModeChanged(active = false))
        } else if (isThreeFingerDragging) {
            isThreeFingerDragging = false
            onEvent(GestureEvent.ButtonState(MouseButtons.LEFT, pressed = false))
            onEvent(GestureEvent.DragModeChanged(active = false))
        } else if (wasTap && !gestureCommitted) {
            when (maxFingerCount) {
                1 -> {
                    onEvent(GestureEvent.Click(MouseButtons.LEFT))
                    lastTouchUpTimeMs = timestampMs
                }

                2 -> {
                    if (timestampMs - lastTwoFingerTapTimeMs <= DOUBLE_TAP_WINDOW_MS) {
                        lastTwoFingerTapTimeMs = -10_000L
                        onEvent(GestureEvent.TriggerAction(GestureAction.SMART_ZOOM, "Smart Zoom"))
                    } else {
                        lastTwoFingerTapTimeMs = timestampMs
                        onEvent(GestureEvent.Click(MouseButtons.RIGHT))
                    }
                }
            }
        }

        activeCount = 0
        maxFingerCount = 0
        gestureCommitted = false
        scrollAccumX = 0f
        scrollAccumY = 0f
        zoomAccum = 0f
    }

    /**
     * Returns the windowed 2-finger scroll velocity in px/ms over the last ~100 ms of active
     * 2-finger movement (ignoring stale pauses and immune to 2->1->0 lift peels / 1-frame droop).
     */
    fun lastScrollVelocity(): Pair<Float, Float> {
        if (scrollSampleCount == 0 || lastScrollMoveMs == 0L) return 0f to 0f
        val idleMs = (lastUpdateTimeMs - lastScrollMoveMs).coerceAtLeast(0L)
        if (idleMs > ScrollFlingPhysics.STALE_PAUSE_MS) return 0f to 0f

        var sumDx = 0f
        var sumDy = 0f
        var sumDt = 0L
        var used = 0
        for (i in 0 until scrollSampleCount) {
            val idx = (scrollSampleHead - 1 - i + SCROLL_VELOCITY_SAMPLES) % SCROLL_VELOCITY_SAMPLES
            val ts = scrollSampleTs[idx]
            if (lastScrollMoveMs - ts > SCROLL_VELOCITY_WINDOW_MS) break
            sumDx += scrollSampleDx[idx]
            sumDy += scrollSampleDy[idx]
            sumDt += scrollSampleDt[idx]
            used++
        }
        if (used == 0 || sumDt <= 0L) return 0f to 0f
        val spanMs = sumDt.coerceAtLeast(8L).toFloat()
        val sign = if (naturalScroll) 1f else -1f
        return ((sumDx / spanMs) * sign) to ((sumDy / spanMs) * sign)
    }

    fun reset() {
        if (isTapDragging || isThreeFingerDragging) {
            onEvent(GestureEvent.ButtonState(MouseButtons.LEFT, pressed = false))
            onEvent(GestureEvent.DragModeChanged(active = false))
        }
        activeCount = 0
        maxFingerCount = 0
        isTapDragging = false
        isThreeFingerDragging = false
        gestureCommitted = false
        scrollAccumX = 0f
        scrollAccumY = 0f
        zoomAccum = 0f
        clearScrollSamples()
    }

    private fun computeCentroid(points: List<TouchPoint>): Pair<Float, Float> {
        var sx = 0f
        var sy = 0f
        for (p in points) {
            sx += p.x
            sy += p.y
        }
        return (sx / points.size) to (sy / points.size)
    }

    private fun computeAverageSpan(points: List<TouchPoint>, cx: Float, cy: Float): Float {
        var sum = 0f
        for (p in points) {
            sum += hypot(p.x - cx, p.y - cy)
        }
        return sum / points.size
    }

    companion object {
        const val TAP_MAX_DURATION_MS = 230L
        const val DOUBLE_TAP_WINDOW_MS = 260L
        const val TAP_MAX_SLOP_PX = 20f
        const val SCROLL_STEP_PX = 26f
        const val SWIPE_THRESHOLD_PX = 95f
        const val PINCH_ZOOM_STEP_PX = 42f
        const val PINCH_GESTURE_THRESHOLD_PX = 82f
        private const val SCROLL_VELOCITY_SAMPLES = 10
        private const val SCROLL_VELOCITY_WINDOW_MS = 100L

        /** Smooth macOS-like velocity acceleration curve. */
        fun applyPointerAcceleration(
            dx: Float,
            dy: Float,
            dtMs: Long,
            sensitivity: Float
        ): Pair<Float, Float> {
            val dist = hypot(dx, dy)
            val speedPxPerMs = dist / dtMs.coerceAtLeast(1L)
            val accel = (0.85f + sqrt(speedPxPerMs) * 1.15f).coerceIn(0.85f, 3.8f)
            val gain = accel * sensitivity
            return (dx * gain) to (dy * gain)
        }
    }
}
