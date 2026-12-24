package com.uncanny.polygamouse.domain.haptic

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.uncanny.polygamouse.domain.model.HapticIntensity

/**
 * macOS Taptic-style haptic feedback engine built on [VibrationEffect.Composition] primitives
 * on API 30/31+ with graceful fallbacks on API 28-29.
 */
class TapticHapticEngine(context: Context) {

    private enum class Pattern {
        CLICK_DOWN,
        CLICK_RELEASE,
        SECONDARY_CLICK,
        SCROLL_TICK,
        GESTURE_COMMIT,
        DRAG_ENGAGED,
        DRAG_RELEASED,
        KEY_TAP,
        CONNECTED,
        SURFACE_LIFTED,
        SURFACE_CALIBRATED
    }

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    @Volatile
    var intensity: HapticIntensity = HapticIntensity.MEDIUM

    private var lastScrollTickMs: Long = 0L

    /** Crisp mechanical Force Touch press-down click. */
    fun playClickDown() = dispatch(Pattern.CLICK_DOWN)

    /** Lighter upward release detent simulating a tactile trackpad snap-back. */
    fun playClickRelease() = dispatch(Pattern.CLICK_RELEASE)

    /** Subtle double-beat click for secondary (right) click. */
    fun playSecondaryClick() = dispatch(Pattern.SECONDARY_CLICK)

    /** Micro-detent tick for scroll wheel notches (throttled to stay crisp, never muddy). */
    fun playScrollTick() {
        if (intensity.scale <= 0f) return
        val now = System.currentTimeMillis()
        if (now - lastScrollTickMs < SCROLL_TICK_MIN_INTERVAL_MS) return
        lastScrollTickMs = now
        dispatch(Pattern.SCROLL_TICK)
    }

    /** Tactile confirmation when a 3/4/5-finger gesture crosses its activation threshold. */
    fun playGestureCommit() = dispatch(Pattern.GESTURE_COMMIT)

    /** Distinct detent for drag lock engaged/released. */
    fun playDragToggle(engaged: Boolean) =
        dispatch(if (engaged) Pattern.DRAG_ENGAGED else Pattern.DRAG_RELEASED)

    /** Crisp low-energy key press tick for the emulated keyboard. */
    fun playKeyTap() = dispatch(Pattern.KEY_TAP)

    /** Expressive confirmation beat when connecting to a host device. */
    fun playConnectedConfirmation() = dispatch(Pattern.CONNECTED)

    /** Soft short tick when Surface Mouse detects the phone was lifted off the surface. */
    fun playSurfaceLifted() = dispatch(Pattern.SURFACE_LIFTED)

    /** Crisp short tick when Surface Mouse finishes recalibrating after being set down. */
    fun playSurfaceCalibrated() = dispatch(Pattern.SURFACE_CALIBRATED)

    private fun dispatch(pattern: Pattern) {
        val scale = intensity.scale
        if (scale <= 0f) return
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val composition = VibrationEffect.startComposition().apply {
                    val hasLowTick = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    when (pattern) {
                        Pattern.CLICK_DOWN -> {
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_CLICK,
                                (0.95f * scale).coerceIn(0.1f, 1f)
                            )
                        }
                        Pattern.CLICK_RELEASE -> {
                            val prim = if (hasLowTick) {
                                VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                            } else {
                                VibrationEffect.Composition.PRIMITIVE_TICK
                            }
                            addPrimitive(prim, (0.45f * scale).coerceIn(0.1f, 1f))
                        }
                        Pattern.SECONDARY_CLICK -> {
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_CLICK,
                                (0.8f * scale).coerceIn(0.1f, 1f)
                            )
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_TICK,
                                (0.5f * scale).coerceIn(0.1f, 1f),
                                28
                            )
                        }
                        Pattern.SCROLL_TICK -> {
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_TICK,
                                (0.52f * scale).coerceIn(0.12f, 1f)
                            )
                        }
                        Pattern.GESTURE_COMMIT -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                addPrimitive(
                                    VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
                                    (0.55f * scale).coerceIn(0.1f, 1f)
                                )
                                addPrimitive(
                                    VibrationEffect.Composition.PRIMITIVE_THUD,
                                    (0.85f * scale).coerceIn(0.1f, 1f),
                                    32
                                )
                            } else {
                                addPrimitive(
                                    VibrationEffect.Composition.PRIMITIVE_CLICK,
                                    (0.9f * scale).coerceIn(0.1f, 1f)
                                )
                            }
                        }
                        Pattern.DRAG_ENGAGED -> {
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_CLICK,
                                (0.75f * scale).coerceIn(0.1f, 1f)
                            )
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_CLICK,
                                (0.55f * scale).coerceIn(0.1f, 1f),
                                45
                            )
                        }
                        Pattern.DRAG_RELEASED -> {
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_TICK,
                                (0.4f * scale).coerceIn(0.1f, 1f)
                            )
                        }
                        Pattern.KEY_TAP -> {
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_TICK,
                                (0.5f * scale).coerceIn(0.08f, 1f)
                            )
                        }
                        Pattern.CONNECTED -> {
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_TICK,
                                (0.5f * scale).coerceIn(0.1f, 1f)
                            )
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_CLICK,
                                (0.9f * scale).coerceIn(0.1f, 1f),
                                55
                            )
                        }
                        Pattern.SURFACE_LIFTED -> {
                            addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_CLICK,
                                (0.95f * scale).coerceIn(0.2f, 1f)
                            )
                        }
                        Pattern.SURFACE_CALIBRATED -> {
                            val prim = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                VibrationEffect.Composition.PRIMITIVE_THUD
                            } else {
                                VibrationEffect.Composition.PRIMITIVE_CLICK
                            }
                            addPrimitive(prim, (1.0f * scale).coerceIn(0.25f, 1f))
                        }
                    }
                }.compose()
                vib.vibrate(composition)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val effectId = when (pattern) {
                    Pattern.SECONDARY_CLICK, Pattern.GESTURE_COMMIT, Pattern.DRAG_ENGAGED, Pattern.SURFACE_CALIBRATED ->
                        VibrationEffect.EFFECT_HEAVY_CLICK
                    Pattern.CONNECTED -> VibrationEffect.EFFECT_DOUBLE_CLICK
                    Pattern.CLICK_DOWN, Pattern.SURFACE_LIFTED -> VibrationEffect.EFFECT_CLICK
                    else -> VibrationEffect.EFFECT_TICK
                }
                vib.vibrate(VibrationEffect.createPredefined(effectId))
            } else {
                val durationMs = when (pattern) {
                    Pattern.SECONDARY_CLICK, Pattern.GESTURE_COMMIT, Pattern.DRAG_ENGAGED, Pattern.SURFACE_CALIBRATED -> 22L
                    Pattern.CONNECTED -> 26L
                    Pattern.SURFACE_LIFTED -> 16L
                    Pattern.CLICK_DOWN -> 14L
                    Pattern.SCROLL_TICK -> 10L
                    else -> 8L
                }
                vib.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: SecurityException) {
            // VIBRATE permission denied.
        } catch (_: RuntimeException) {
            // Graceful fallback for OEM devices rejecting specific composition primitives.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)) }
            }
        }
    }

    companion object {
        private const val SCROLL_TICK_MIN_INTERVAL_MS = 32L
    }
}
