package com.uncanny.polygamouse

import com.uncanny.polygamouse.domain.gesture.GestureEvent
import com.uncanny.polygamouse.domain.gesture.MultiTouchGestureEngine
import com.uncanny.polygamouse.domain.gesture.TouchPoint
import com.uncanny.polygamouse.domain.model.GestureAction
import com.uncanny.polygamouse.domain.model.MouseButtons
import com.uncanny.polygamouse.domain.model.TrackpadGestureConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiTouchGestureEngineTest {

    @Test
    fun singleFingerTap_emitsLeftClick() {
        val events = mutableListOf<GestureEvent>()
        val engine = MultiTouchGestureEngine { events.add(it) }

        engine.onTouchFrame(listOf(TouchPoint(1, 100f, 100f)), 0L)
        engine.onTouchFrame(listOf(TouchPoint(1, 102f, 101f)), 50L)
        engine.onTouchFrame(emptyList(), 90L)

        assertTrue(events.any { it is GestureEvent.Click && it.buttonMask == MouseButtons.LEFT })
    }

    @Test
    fun twoFingerTap_emitsRightClick() {
        val events = mutableListOf<GestureEvent>()
        val engine = MultiTouchGestureEngine { events.add(it) }

        engine.onTouchFrame(listOf(TouchPoint(1, 100f, 100f), TouchPoint(2, 160f, 100f)), 0L)
        engine.onTouchFrame(emptyList(), 80L)

        assertTrue(events.any { it is GestureEvent.Click && it.buttonMask == MouseButtons.RIGHT })
    }

    @Test
    fun twoFingerScroll_respectsNaturalVsClassicDirection() {
        val naturalEvents = mutableListOf<GestureEvent>()
        val naturalEngine = MultiTouchGestureEngine { naturalEvents.add(it) }.apply {
            naturalScroll = true
        }
        naturalEngine.onTouchFrame(listOf(TouchPoint(1, 100f, 100f), TouchPoint(2, 160f, 100f)), 0L)
        naturalEngine.onTouchFrame(listOf(TouchPoint(1, 100f, 140f), TouchPoint(2, 160f, 140f)), 20L)

        val naturalScrollEvent = naturalEvents.filterIsInstance<GestureEvent.Scroll>().first()
        assertTrue(naturalScrollEvent.wheelY > 0)

        val classicEvents = mutableListOf<GestureEvent>()
        val classicEngine = MultiTouchGestureEngine { classicEvents.add(it) }.apply {
            naturalScroll = false
        }
        classicEngine.onTouchFrame(listOf(TouchPoint(1, 100f, 100f), TouchPoint(2, 160f, 100f)), 0L)
        classicEngine.onTouchFrame(listOf(TouchPoint(1, 100f, 140f), TouchPoint(2, 160f, 140f)), 20L)

        val classicScrollEvent = classicEvents.filterIsInstance<GestureEvent.Scroll>().first()
        assertTrue(classicScrollEvent.wheelY < 0)
    }

    @Test
    fun threeFingerSwipeUp_triggersMissionControl() {
        val events = mutableListOf<GestureEvent>()
        val engine = MultiTouchGestureEngine { events.add(it) }

        val start = listOf(TouchPoint(1, 100f, 300f), TouchPoint(2, 150f, 300f), TouchPoint(3, 200f, 300f))
        val end = listOf(TouchPoint(1, 100f, 140f), TouchPoint(2, 150f, 140f), TouchPoint(3, 200f, 140f))
        engine.onTouchFrame(start, 0L)
        engine.onTouchFrame(end, 60L)
        engine.onTouchFrame(emptyList(), 100L)

        val triggered = events.filterIsInstance<GestureEvent.TriggerAction>()
        assertEquals(1, triggered.size)
        assertEquals(GestureAction.MISSION_CONTROL, triggered.first().action)
    }

    @Test
    fun threeFingerDrag_holdsLeftButtonAndMoves() {
        val events = mutableListOf<GestureEvent>()
        val engine = MultiTouchGestureEngine { events.add(it) }.apply {
            gestureConfig = TrackpadGestureConfig(threeFingerDrag = true)
        }

        val start = listOf(TouchPoint(1, 100f, 200f), TouchPoint(2, 150f, 200f), TouchPoint(3, 200f, 200f))
        val moved = listOf(TouchPoint(1, 140f, 220f), TouchPoint(2, 190f, 220f), TouchPoint(3, 240f, 220f))
        engine.onTouchFrame(start, 0L)
        engine.onTouchFrame(moved, 20L)
        engine.onTouchFrame(emptyList(), 80L)

        assertTrue(events.any { it is GestureEvent.ButtonState && it.buttonMask == MouseButtons.LEFT && it.pressed })
        assertTrue(events.any { it is GestureEvent.Move })
        assertTrue(events.any { it is GestureEvent.ButtonState && it.buttonMask == MouseButtons.LEFT && !it.pressed })
    }

    @Test
    fun fiveFingerSpread_triggersShowDesktop() {
        val events = mutableListOf<GestureEvent>()
        val engine = MultiTouchGestureEngine { events.add(it) }

        val tight = listOf(
            TouchPoint(1, 180f, 200f), TouchPoint(2, 200f, 180f),
            TouchPoint(3, 220f, 200f), TouchPoint(4, 200f, 220f), TouchPoint(5, 200f, 200f)
        )
        val spread = listOf(
            TouchPoint(1, 40f, 200f), TouchPoint(2, 200f, 40f),
            TouchPoint(3, 360f, 200f), TouchPoint(4, 200f, 360f), TouchPoint(5, 200f, 200f)
        )
        engine.onTouchFrame(tight, 0L)
        engine.onTouchFrame(spread, 90L)

        val triggered = events.filterIsInstance<GestureEvent.TriggerAction>()
        assertEquals(GestureAction.SHOW_DESKTOP, triggered.first().action)
    }

    @Test
    fun fourFingerSwipes_areInvertedAcrossAllDirections() {
        fun swipe(dx: Float, dy: Float): GestureAction {
            val events = mutableListOf<GestureEvent>()
            val engine = MultiTouchGestureEngine { events.add(it) }
            val start = listOf(
                TouchPoint(1, 200f, 200f),
                TouchPoint(2, 230f, 200f),
                TouchPoint(3, 260f, 200f),
                TouchPoint(4, 290f, 200f)
            )
            val end = start.map { it.copy(x = it.x + dx, y = it.y + dy) }
            engine.onTouchFrame(start, 0L)
            engine.onTouchFrame(end, 60L)
            engine.onTouchFrame(emptyList(), 100L)
            return events.filterIsInstance<GestureEvent.TriggerAction>().single().action
        }

        // Physical left/right/up/down swipes emit the inverted 4-finger actions
        assertEquals(GestureAction.SPACE_RIGHT, swipe(dx = -160f, dy = 0f))
        assertEquals(GestureAction.SPACE_LEFT, swipe(dx = 160f, dy = 0f))
        assertEquals(GestureAction.APP_EXPOSE, swipe(dx = 0f, dy = -160f))
        assertEquals(GestureAction.MISSION_CONTROL, swipe(dx = 0f, dy = 160f))
    }

    @Test
    fun twoFingerFling_fingerPeelBeforeLift_preservesScrollVelocity() {
        val engine = MultiTouchGestureEngine { }
        // Fast downward 2-finger flick
        engine.onTouchFrame(listOf(TouchPoint(1, 100f, 100f), TouchPoint(2, 160f, 100f)), 0L)
        engine.onTouchFrame(listOf(TouchPoint(1, 100f, 130f), TouchPoint(2, 160f, 130f)), 16L)
        engine.onTouchFrame(listOf(TouchPoint(1, 100f, 165f), TouchPoint(2, 160f, 165f)), 32L)
        // One finger lifts slightly before the other (2 -> 1 -> 0) and drags slightly slower/back
        engine.onTouchFrame(listOf(TouchPoint(1, 100f, 166f)), 48L)
        engine.onTouchFrame(listOf(TouchPoint(1, 100f, 166f)), 64L)
        val (_, vy) = engine.lastScrollVelocity()
        assertTrue("Expected strong preserved 2F scroll velocity after 2->1 lift peel, got $vy", vy > 1.0f)
    }

    @Test
    fun twoFingerFling_withSlowDroopAndSlightSpread_preservesVelocityWithoutZoom() {
        val events = mutableListOf<GestureEvent>()
        val engine = MultiTouchGestureEngine { events.add(it) }
        // Fast downward 2F flick with ~5 px natural finger spread per frame (must NOT hijack to zoom)
        engine.onTouchFrame(listOf(TouchPoint(1, 100f, 100f), TouchPoint(2, 160f, 100f)), 0L)
        engine.onTouchFrame(listOf(TouchPoint(1, 95f, 132f), TouchPoint(2, 165f, 132f)), 16L)
        engine.onTouchFrame(listOf(TouchPoint(1, 90f, 166f), TouchPoint(2, 170f, 166f)), 32L)
        // Slow deceleration frame right before lift
        engine.onTouchFrame(listOf(TouchPoint(1, 90f, 168f), TouchPoint(2, 170f, 168f)), 48L)
        engine.onTouchFrame(emptyList(), 60L)

        val (_, vy) = engine.lastScrollVelocity()
        assertTrue("Expected exact windowed velocity ~1.4 px/ms (got $vy)", vy in 1.2f..1.7f)
        assertTrue(
            "Did not expect spurious zoom action during fast 2F scroll",
            events.none {
                it is GestureEvent.TriggerAction &&
                    (it.action == GestureAction.ZOOM_IN || it.action == GestureAction.ZOOM_OUT)
            }
        )
    }
}
