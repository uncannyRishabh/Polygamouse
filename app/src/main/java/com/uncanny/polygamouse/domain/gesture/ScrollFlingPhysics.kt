package com.uncanny.polygamouse.domain.gesture

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sign

/**
 * Pure Kotlin, zero-allocation weighted scroll-wheel fling physics shared by
 * Trackpad 2-finger scrolling and Mouse Mode's tactile scroll wheel.
 *
 * Models a precision magnetic free-spin wheel (e.g., MagSpeed / Magic Trackpad):
 *  - Gentle slow drags stop immediately with zero runaway drift.
 *  - Brisk flicks receive a progressive acceleration boost (capped at 3.2×).
 *  - Two-phase exponential decay: low-friction coasting at high speed, then crisp
 *    detent friction at low speed so scrolling settles cleanly.
 */
object ScrollFlingPhysics {
    const val MIN_FLING_SPEED_PX_PER_MS = 0.28f
    const val STOP_SPEED_PX_PER_MS = 0.08f
    const val FREE_SPIN_THRESHOLD_PX_PER_MS = 0.80f
    const val FREE_SPIN_TAU_MS = 400f
    const val DETENT_TAU_MS = 145f
    const val MAX_FLING_BOOST = 3.2f
    const val MAX_INITIAL_VELOCITY_PX_PER_MS = 7.5f
    const val STALE_PAUSE_MS = 110L
    const val EMA_ALPHA = 0.45f

    /** Updates an EMA-smoothed velocity sample without allocating. */
    fun smoothVelocity(previous: Float, sample: Float): Float {
        if (abs(previous) < 0.01f) return sample
        return previous + EMA_ALPHA * (sample - previous)
    }

    /**
     * Converts a raw release velocity (px/ms) into an accelerated initial fling velocity.
     * Returns 0f when the release is below [MIN_FLING_SPEED_PX_PER_MS] or stale.
     */
    fun boostedReleaseVelocity(rawPxPerMs: Float, idleSinceLastMoveMs: Long = 0L): Float {
        if (idleSinceLastMoveMs > STALE_PAUSE_MS) return 0f
        val speed = abs(rawPxPerMs)
        if (speed < MIN_FLING_SPEED_PX_PER_MS) return 0f
        val normalized = (speed - MIN_FLING_SPEED_PX_PER_MS) / 1.35f
        val gain = (1.0f + normalized.pow(1.25f) * 1.4f).coerceIn(1.0f, MAX_FLING_BOOST)
        return (sign(rawPxPerMs) * speed * gain).coerceIn(
            -MAX_INITIAL_VELOCITY_PX_PER_MS,
            MAX_INITIAL_VELOCITY_PX_PER_MS
        )
    }

    /**
     * Advances velocity by [dtMs] using frame-rate-independent two-phase exponential decay.
     * Returns 0f once velocity falls below [STOP_SPEED_PX_PER_MS].
     */
    fun stepVelocity(velocity: Float, dtMs: Float): Float {
        val speed = abs(velocity)
        if (speed < STOP_SPEED_PX_PER_MS) return 0f
        val tau = if (speed >= FREE_SPIN_THRESHOLD_PX_PER_MS) FREE_SPIN_TAU_MS else DETENT_TAU_MS
        val decayed = velocity * exp(-dtMs / tau)
        return if (abs(decayed) < STOP_SPEED_PX_PER_MS) 0f else decayed
    }
}
