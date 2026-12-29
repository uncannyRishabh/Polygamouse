package com.uncanny.polygamouse

import com.uncanny.polygamouse.domain.gesture.ScrollFlingPhysics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ScrollFlingPhysicsTest {

    @Test
    fun slowReleaseOrStalePause_producesZeroFling() {
        assertEquals(0f, ScrollFlingPhysics.boostedReleaseVelocity(0.20f), 0.0001f)
        assertEquals(0f, ScrollFlingPhysics.boostedReleaseVelocity(-0.24f), 0.0001f)
        assertEquals(0f, ScrollFlingPhysics.boostedReleaseVelocity(2.5f, idleSinceLastMoveMs = 120L), 0.0001f)
    }

    @Test
    fun fastFlick_acceleratesProgressivelyAndCaps() {
        val gentle = abs(ScrollFlingPhysics.boostedReleaseVelocity(0.6f))
        val brisk = abs(ScrollFlingPhysics.boostedReleaseVelocity(2.0f))
        val extreme = abs(ScrollFlingPhysics.boostedReleaseVelocity(5.0f))

        assertTrue("Expected brisk flick to accelerate past raw speed", brisk > 2.0f)
        assertTrue("Expected brisk gain > gentle gain", brisk / 2.0f > gentle / 0.6f)
        assertTrue("Expected velocity capped cleanly", extreme <= ScrollFlingPhysics.MAX_INITIAL_VELOCITY_PX_PER_MS)
    }

    @Test
    fun twoPhaseDecay_coastsLongerAtHighSpeedAndSettlesCrisply() {
        val highStart = 3.0f
        val highAfter = ScrollFlingPhysics.stepVelocity(highStart, 16f)
        val highRatio = highAfter / highStart

        val lowStart = 0.5f
        val lowAfter = ScrollFlingPhysics.stepVelocity(lowStart, 16f)
        val lowRatio = lowAfter / lowStart

        assertTrue("Free-spin should retain more momentum than detent catch", highRatio > lowRatio)

        var v = -3.0f
        repeat(200) {
            v = ScrollFlingPhysics.stepVelocity(v, 16f)
        }
        assertEquals(0f, v, 0.0001f)
    }
}
