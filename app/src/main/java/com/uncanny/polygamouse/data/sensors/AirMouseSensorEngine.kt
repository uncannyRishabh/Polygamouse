package com.uncanny.polygamouse.data.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.uncanny.polygamouse.domain.model.MouseTrackingMode
import com.uncanny.polygamouse.domain.model.SurfaceCalibrationState
import com.uncanny.polygamouse.domain.model.SurfaceProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin 3D vector helper (zero Android dependencies for deterministic JVM testing).
 */
data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )
    fun norm(): Float = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val n = norm()
        return if (n > 1e-5f) Vec3(x / n, y / n, z / n) else Vec3(0f, 0f, 1f)
    }

    /**
     * Exact SO(3) Rodrigues rotation of this vector by [angleRad] around unit [axis].
     * Preserves vector length with zero small-angle Euler drift.
     */
    fun rotatedAround(axis: Vec3, angleRad: Float): Vec3 {
        val c = cos(angleRad)
        val s = sin(angleRad)
        val kDotV = axis.dot(this)
        val kCrossV = axis.cross(this)
        return Vec3(
            x * c + kCrossV.x * s + axis.x * kDotV * (1f - c),
            y * c + kCrossV.y * s + axis.y * kDotV * (1f - c),
            z * c + kCrossV.z * s + axis.z * kDotV * (1f - c)
        )
    }
}

/**
 * Zero-allocation 2nd-order Butterworth low-pass biquad filter (direct form II transposed).
 * Attenuates 25-55 Hz stick-slip chatter by -15..-25 dB while preserving 1-8 Hz hand pushes.
 */
private class BiquadLowPass {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private var z1 = 0f
    private var z2 = 0f
    private var configuredFs = -1f
    private var configuredFc = -1f

    fun configure(sampleRateHz: Float, cutoffHz: Float) {
        val fs = sampleRateHz.coerceIn(25f, 500f)
        val fc = cutoffHz.coerceIn(2f, fs * 0.42f)
        if (configuredFs > 0f && abs(fs - configuredFs) / configuredFs < 0.05f && abs(fc - configuredFc) < 0.25f) {
            return
        }
        configuredFs = fs
        configuredFc = fc

        val omega = (2.0 * PI * fc / fs)
        val sinW = sin(omega).toFloat()
        val cosW = cos(omega).toFloat()
        val alpha = sinW / sqrt(2f) // Q = 0.7071 (Butterworth)
        val a0 = 1f + alpha

        b0 = ((1f - cosW) * 0.5f) / a0
        b1 = (1f - cosW) / a0
        b2 = ((1f - cosW) * 0.5f) / a0
        a1 = (-2f * cosW) / a0
        a2 = (1f - alpha) / a0
    }

    fun filter(x: Float): Float {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    fun reset() {
        z1 = 0f
        z2 = 0f
    }
}

/**
 * Stroke-aware velocity integrator phases (Layer 4).
 */
enum class MotionPhase {
    IDLE,
    STROKE_ACTIVE,
    BRAKE_SETTLE
}

/**
 * Snapshot of surface calibration diagnostics surfaced cleanly to Mouse Mode UI.
 */
data class SurfaceDiagnostics(
    val state: SurfaceCalibrationState = SurfaceCalibrationState.UNCALIBRATED,
    val calibratedTiltDeg: Float = 0f,
    val liveDriftDeg: Float = 0f,
    val statusHint: String = "Rest phone to calibrate",
    val calibrationProgress: Float = 0f
)

/**
 * 4-Layer, strictly O(1), zero-allocation pure-IMU Surface Mouse Processor:
 *  - **Layer 1 (Zero-Poisoning Attitude)**: Anchors full 3D `restGravityVec` during raw ZUPT
 *    (`tau = 0.07s`) and rotates purely by SO(3) Rodrigues gyro during strokes (`corrGain = 0`).
 *    Deletes the moving `magErr < 0.25` Mahony branch that absorbed horizontal slides into gravity.
 *  - **Layer 2 (Gravity-Independent Hysteresis SHOE ZUPT)**: Uses a 6-sample circular window of
 *    raw 3-axis variance + bias-corrected gyro energy with self-calibrated enter/exit hysteresis.
 *  - **Layer 3 (Snag & Stick-Slip Pre-Filter)**: 3-sample median filter deletes 1-2 sample desk
 *    snag impulses; 2nd-order Butterworth LPF (`8-18 Hz`) crushes 25-55 Hz chatter; `±3.0 m/s²`
 *    clamp prevents asymmetric clipping from fabricating reverse velocity.
 *  - **Layer 4 (Stroke-Aware Integrator & Brake Settle)**: `IDLE -> STROKE_ACTIVE -> BRAKE_SETTLE`
 *    with `tau = 1.8s` active bleed, asymmetric braking (`1.20×`), orthogonal cross-axis damping
 *    (`tau_ortho = 0.10s`), and waveform-gated brake settle (ZUPT, pulse end, or >65ms whip reversal).
 */
class SurfaceMouseProcessor {

    @Volatile var dpi: Int = 1200
    @Volatile var accelerationEnabled: Boolean = true
    @Volatile var active: Boolean = false
    @Volatile var profile: SurfaceProfile = SurfaceProfile.ADAPTIVE
    @Volatile var smoothing: Float = 0.55f
        set(value) {
            field = value.coerceIn(0f, 1f)
            updateCutoffHz()
        }

    var onStoppedOrLifted: (() -> Unit)? = null

    // Trace diagnostics (primitive fields, zero allocation)
    var lastLinAccel: Vec3 = Vec3()
        private set
    var lastRestGravityVec: Vec3 = Vec3(0f, 0f, 9.81f)
        private set
    var lastSurfAx: Float = 0f
        private set
    var lastSurfAy: Float = 0f
        private set
    var lastVelX: Float = 0f
        private set
    var lastVelY: Float = 0f
        private set
    var lastZuptActive: Boolean = true
        private set
    var lastRawAccelVar: Float = 0f
        private set
    var lastGyroEnergy: Float = 0f
        private set
    var lastPhase: MotionPhase = MotionPhase.IDLE
        private set
    var lastCorrGain: Float = 0f
        private set

    // Layer 1: Full 3D resting gravity vector (rotated purely by gyro during motion)
    private var restGravityVec: Vec3 = Vec3(0f, 0f, 9.81f)
    private var macroNormal: Vec3 = Vec3(0f, 0f, 1f)
    private var accelBias: Vec3 = Vec3() // Used only on virtual TYPE_LINEAR_ACCELERATION fallback
    private var gyroBias: Vec3 = Vec3()
    private var hasGravitySample: Boolean = false
    private var hasGyroSample: Boolean = false
    private var calibratedGravityMag: Float = 9.81f
    private var calibratedTiltDeg: Float = 0f
    private var lastGyroTimestampNs: Long = 0L
    private var liveGyroMagRadS: Float = 0f
    private var livePitchRateRadS: Float = 0f
    private var liveRollRateRadS: Float = 0f
    private var liveYawRateRadS: Float = 0f
    private var continuousMovingNs: Long = 0L

    // Layer 2: Gravity-independent raw-sensor SHOE ring buffer (W = 6)
    private val shoeAx = FloatArray(SHOE_WINDOW)
    private val shoeAy = FloatArray(SHOE_WINDOW)
    private val shoeAz = FloatArray(SHOE_WINDOW)
    private val shoeG2 = FloatArray(SHOE_WINDOW)
    private var shoeIdx = 0
    private var shoeCount = 0

    // Self-calibrated noise thresholds
    private var restAccelVar: Float = 0.00018f
    private var restGyroVar: Float = 0.00005f
    private var restStdA: Float = 0.0085f
    private var enterAccelVarThr: Float = 0.0006f
    private var exitAccelVarThr: Float = 0.0020f
    private var enterGyroEnergyThr: Float = 0.0004f
    private var exitLinMagThr: Float = 0.085f
    private var adaptiveDeadzone: Float = 0.030f

    private var isStationaryRaw: Boolean = true
    private var zuptEnterStreak: Int = 0
    private var zuptExitStreak: Int = 0
    private var stationaryDurationNs: Long = 0L

    // Layer 3: 3-sample median + 2nd-order Butterworth LPF (per axis)
    private var medAx1 = 0f
    private var medAx2 = 0f
    private var medAy1 = 0f
    private var medAy2 = 0f
    private var medCount = 0
    private var lpfCutoffHz = 12.5f
    private val lpfX = BiquadLowPass()
    private val lpfY = BiquadLowPass()

    // Layer 4: Stroke-aware state machine
    private var phase: MotionPhase = MotionPhase.IDLE
    private var velX: Float = 0f
    private var velY: Float = 0f
    private var strokeDirX: Float = 0f
    private var strokeDirY: Float = 0f
    private var strokeDirLatched: Boolean = false
    private var blockedDirX: Float = 0f
    private var blockedDirY: Float = 0f
    private var brakeQuietStreak: Int = 0
    private var whipDurationNs: Long = 0L

    // State & calibration tracking
    private var state: SurfaceCalibrationState = SurfaceCalibrationState.UNCALIBRATED
    private val calAccelSamples = ArrayList<Vec3>(48)
    private val calGyroSamples = ArrayList<Vec3>(48)
    private var calStartNs: Long = 0L
    private var calUnstableCount: Int = 0
    private var lastDriftDeg: Float = 0f
    private var driftStartNs: Long = 0L
    private var liftNormalStreak: Int = 0
    // O(1) 4-gate Air-vs-Surface landing accumulator (zero allocations)
    private var landStartNs: Long = 0L
    private var landSampleCount: Int = 0
    private var landSumAx: Float = 0f
    private var landSumAy: Float = 0f
    private var landSumAz: Float = 0f
    private var landAnchorNormal: Vec3 = Vec3(0f, 0f, 1f)
    private var hasLandAnchor: Boolean = false

    private var lastTimestampNs: Long = 0L
    private var suppressUntilNs: Long = 0L
    private var latestEventTimestampNs: Long = 0L
    private var latestRawGyroSample: Vec3 = Vec3()

    var diagnostics: SurfaceDiagnostics = SurfaceDiagnostics()
        private set

    init {
        updateCutoffHz()
    }

    private fun updateCutoffHz() {
        // smoothing 0.0 -> 17 Hz (snappy), 0.55 -> 12.0 Hz (balanced), 1.0 -> 8.0 Hz (silky)
        lpfCutoffHz = 17.0f - smoothing * 9.0f
    }

    fun requestRecalibrate() {
        calAccelSamples.clear()
        calGyroSamples.clear()
        calStartNs = 0L
        calUnstableCount = 0
        driftStartNs = 0L
        liftNormalStreak = 0
        resetLandingDetector()
        resetShoeWindow()
        resetFilters()
        resetVelocity()
        state = SurfaceCalibrationState.CALIBRATING
        updateDiagnostics(0f)
    }

    private fun resetLandingDetector() {
        landStartNs = 0L
        landSampleCount = 0
        landSumAx = 0f
        landSumAy = 0f
        landSumAz = 0f
        hasLandAnchor = false
    }

    fun resetVelocity() {
        velX = 0f
        velY = 0f
        lastVelX = 0f
        lastVelY = 0f
        strokeDirX = 0f
        strokeDirY = 0f
        strokeDirLatched = false
        blockedDirX = 0f
        blockedDirY = 0f
        brakeQuietStreak = 0
        whipDurationNs = 0L
        phase = MotionPhase.IDLE
        lastPhase = MotionPhase.IDLE
        stationaryDurationNs = 0L
        continuousMovingNs = 0L
        lastTimestampNs = 0L
        onStoppedOrLifted?.invoke()
    }

    private fun resetFilters() {
        medAx1 = 0f
        medAx2 = 0f
        medAy1 = 0f
        medAy2 = 0f
        medCount = 0
        lpfX.reset()
        lpfY.reset()
    }

    private fun resetShoeWindow() {
        shoeIdx = 0
        shoeCount = 0
        zuptEnterStreak = 0
        zuptExitStreak = 0
        isStationaryRaw = true
        lastZuptActive = true
    }

    fun notifyButtonInteraction(timestampNs: Long = latestEventTimestampNs) {
        if (timestampNs > 0L) {
            suppressUntilNs = maxOf(suppressUntilNs, timestampNs + BUTTON_SUPPRESS_NS)
        }
        velX = 0f
        velY = 0f
        lastVelX = 0f
        lastVelY = 0f
        phase = MotionPhase.IDLE
        lastPhase = MotionPhase.IDLE
        resetFilters()
    }

    /** Fallback gravity setter for virtual-sensor path (when TYPE_ACCELEROMETER is absent). */
    fun updateGravity(gx: Float, gy: Float, gz: Float) {
        val g = Vec3(gx, gy, gz)
        val norm = g.norm()
        if (norm <= 0.5f) return
        if (!hasGravitySample) {
            restGravityVec = g
            calibratedGravityMag = norm
            hasGravitySample = true
        } else {
            restGravityVec = restGravityVec * 0.70f + g * 0.30f
            calibratedGravityMag = restGravityVec.norm()
        }
    }

    /**
     * Direct gyro update (used by unit tests & virtual-sensor fallback).
     * Rotates `restGravityVec` by exact SO(3) Rodrigues integration.
     */
    fun updateGyro(gx: Float, gy: Float, gz: Float, timestampNs: Long) {
        val prevNs = lastGyroTimestampNs
        lastGyroTimestampNs = timestampNs
        val dtSec = if (prevNs > 0L) {
            ((timestampNs - prevNs) / 1_000_000_000f).coerceIn(0.0005f, 0.05f)
        } else {
            0f
        }
        applyGyroSample(gx, gy, gz, dtSec)
    }

    /**
     * Causal gyro integration over `[dtSec]` called synchronously at the accelerometer timestamp
     * by [AirMouseSensorEngine]'s interpolating ring buffer.
     */
    fun integrateGyroSynchronized(gx: Float, gy: Float, gz: Float, dtSec: Float) {
        applyGyroSample(gx, gy, gz, dtSec.coerceIn(0f, 0.05f))
    }

    private fun applyGyroSample(gx: Float, gy: Float, gz: Float, dtSec: Float) {
        hasGyroSample = true
        val rawOmega = Vec3(gx, gy, gz)
        latestRawGyroSample = rawOmega

        if (state == SurfaceCalibrationState.CALIBRATING || state == SurfaceCalibrationState.HOLD_STILL) {
            if (calGyroSamples.size < 120) {
                calGyroSamples.add(rawOmega)
            }
        }

        val omega = rawOmega - gyroBias
        liveGyroMagRadS = omega.norm()

        if (dtSec > 0f && hasGravitySample) {
            val rotVec = omega * -dtSec
            val angle = rotVec.norm()
            if (angle > 1e-6f) {
                val axis = rotVec * (1f / angle)
                restGravityVec = restGravityVec.rotatedAround(axis, angle)
            }
        }

        val liveNormal = restGravityVec.normalized()
        val (liveRight, liveForward) = buildTangentBasis(liveNormal)
        livePitchRateRadS = abs(omega.dot(liveRight))
        liveRollRateRadS = abs(omega.dot(liveForward))
        liveYawRateRadS = abs(omega.dot(liveNormal))
    }

    fun updateGyroYaw(gx: Float, gy: Float, gz: Float) {
        val omega = Vec3(gx, gy, gz) - gyroBias
        val liveNormal = restGravityVec.normalized()
        val (liveRight, liveForward) = buildTangentBasis(liveNormal)
        livePitchRateRadS = abs(omega.dot(liveRight))
        liveRollRateRadS = abs(omega.dot(liveForward))
        liveYawRateRadS = abs(omega.dot(liveNormal))
        liveGyroMagRadS = omega.norm()
        latestRawGyroSample = Vec3(gx, gy, gz)
    }

    /**
     * Primary real-device entry point: processes raw `TYPE_ACCELEROMETER` (m/s²).
     */
    fun processRawAccelerometer(ax: Float, ay: Float, az: Float, timestampNs: Long): Pair<Float, Float>? {
        val totalAccel = Vec3(ax, ay, az)
        val rawNorm = totalAccel.norm()
        if (rawNorm <= 0.5f) return null

        if (!hasGravitySample) {
            restGravityVec = totalAccel
            calibratedGravityMag = rawNorm.coerceIn(MIN_GRAVITY_MS2, MAX_GRAVITY_MS2)
            hasGravitySample = true
        }

        // Layer 2: Update gravity-independent raw-sensor SHOE window FIRST (never poisoned by estG!)
        val g2 = if (hasGyroSample) {
            val w = latestRawGyroSample - gyroBias
            w.x * w.x + w.y * w.y + w.z * w.z
        } else {
            0f
        }
        pushShoeSample(ax, ay, az, g2)
        val (rawVar, gyroEnergy) = computeShoeStats()
        lastRawAccelVar = rawVar
        lastGyroEnergy = gyroEnergy

        // Compute dtSec cleanly
        val dtSec = if (lastTimestampNs > 0L) {
            ((timestampNs - lastTimestampNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        } else {
            0.0087f
        }

        // Compute tentative linear acceleration using gyro-rotated restGravityVec
        val linear = totalAccel - restGravityVec
        val liveNormal = restGravityVec.normalized()
        val (liveRight, liveForward) = buildTangentBasis(liveNormal)
        val lin2dMag = hypot(linear.dot(liveRight), linear.dot(liveForward))

        // Update hysteresis SHOE stationarity flag (decoupled from vel and estG error!)
        updateShoeHysteresis(rawVar, gyroEnergy, lin2dMag)

        // Layer 1: Zero-poisoning attitude correction (strictly OFF during strokes & stroke-onset frames!)
        lastCorrGain = 0f
        if (state == SurfaceCalibrationState.CALIBRATED) {
            if (isStationaryRaw) {
                continuousMovingNs = 0L
                val magErr = abs(rawNorm - calibratedGravityMag)
                // Freeze restGravityVec the instant rawVar rises above enterAccelVarThr so the
                // 2-4 frames of SHOE exit hysteresis can never poison gravity with a push onset.
                if (stationaryDurationNs >= REST_GRAVITY_HOLD_NS &&
                    zuptExitStreak == 0 &&
                    rawVar < enterAccelVarThr &&
                    magErr < 1.2f
                ) {
                    val gain = 1f - exp(-dtSec / REST_GRAVITY_TAU_SEC)
                    restGravityVec = restGravityVec * (1f - gain) + totalAccel * gain
                    calibratedGravityMag = restGravityVec.norm().coerceIn(MIN_GRAVITY_MS2, MAX_GRAVITY_MS2)
                    lastCorrGain = gain
                }
            } else {
                continuousMovingNs += (dtSec * 1_000_000_000f).toLong()
                // Safety backstop only after > 3.5 s of uninterrupted non-stationary motion
                if (continuousMovingNs > CONTINUOUS_MOTION_BACKSTOP_NS) {
                    val magErr = abs(rawNorm - calibratedGravityMag)
                    if (magErr < 0.35f) {
                        val gain = 1f - exp(-dtSec / BACKSTOP_GRAVITY_TAU_SEC)
                        restGravityVec = restGravityVec * (1f - gain) + totalAccel * gain
                        lastCorrGain = gain
                    }
                }
            }
        } else if (state == SurfaceCalibrationState.CALIBRATING || state == SurfaceCalibrationState.HOLD_STILL) {
            restGravityVec = restGravityVec * 0.7f + totalAccel * 0.3f
            calibratedGravityMag = restGravityVec.norm().coerceIn(MIN_GRAVITY_MS2, MAX_GRAVITY_MS2)
        }

        lastRestGravityVec = restGravityVec
        val finalLinear = totalAccel - restGravityVec
        return processPipeline(
            linearAccel = finalLinear,
            totalAccelOrLinear = totalAccel,
            gNorm = rawNorm,
            timestampNs = timestampNs,
            isRawAccelPath = true
        )
    }

    /** Fallback virtual-sensor entry point (when TYPE_ACCELEROMETER is absent). */
    fun processLinearAccel(ax: Float, ay: Float, az: Float, timestampNs: Long): Pair<Float, Float>? {
        val linear = Vec3(ax, ay, az)
        val g2 = if (hasGyroSample) {
            val w = latestRawGyroSample - gyroBias
            w.x * w.x + w.y * w.y + w.z * w.z
        } else {
            0f
        }
        pushShoeSample(ax, ay, az, g2)
        val (rawVar, gyroEnergy) = computeShoeStats()
        lastRawAccelVar = rawVar
        lastGyroEnergy = gyroEnergy
        val liveNormal = restGravityVec.normalized()
        val (liveRight, liveForward) = buildTangentBasis(liveNormal)
        val lin2dMag = hypot((linear - accelBias).dot(liveRight), (linear - accelBias).dot(liveForward))
        updateShoeHysteresis(rawVar, gyroEnergy, lin2dMag)
        return processPipeline(
            linearAccel = linear,
            totalAccelOrLinear = linear,
            gNorm = restGravityVec.norm(),
            timestampNs = timestampNs,
            isRawAccelPath = false
        )
    }

    private fun processPipeline(
        linearAccel: Vec3,
        totalAccelOrLinear: Vec3,
        gNorm: Float,
        timestampNs: Long,
        isRawAccelPath: Boolean
    ): Pair<Float, Float>? {
        latestEventTimestampNs = timestampNs
        lastLinAccel = linearAccel

        if (!hasGravitySample) {
            state = SurfaceCalibrationState.CALIBRATING
            updateDiagnostics(0f)
            lastTimestampNs = timestampNs
            return null
        }

        val liveNormal = restGravityVec.normalized()

        if (state == SurfaceCalibrationState.UNCALIBRATED) {
            requestRecalibrate()
        }

        if (state == SurfaceCalibrationState.CALIBRATING || state == SurfaceCalibrationState.HOLD_STILL) {
            lastTimestampNs = timestampNs
            collectCalibrationSample(
                sampleGravityDir = liveNormal,
                gNorm = gNorm,
                sampleAccel = totalAccelOrLinear,
                timestampNs = timestampNs,
                isRawAccelPath = isRawAccelPath
            )
            return null
        }

        val prevNs = lastTimestampNs
        lastTimestampNs = timestampNs
        if (prevNs == 0L) return null
        val dtSec = ((timestampNs - prevNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)

        val rawTiltDeg = angleBetweenDeg(liveNormal, Vec3(0f, 0f, 1f))
        val effectiveLiveTilt = if (liveNormal.z >= 0f) rawTiltDeg else 180f - rawTiltDeg
        val maxTiltAllowed = if (profile == SurfaceProfile.ADAPTIVE) MAX_ADAPTIVE_TILT_DEG else MAX_DESK_TILT_DEG

        val driftWarningDeg = if (profile == SurfaceProfile.ADAPTIVE) {
            ADAPTIVE_DRIFT_WARNING_DEG
        } else {
            DESK_DRIFT_WARNING_DEG
        }
        val driftDeg = angleBetweenDeg(liveNormal, macroNormal)
        lastDriftDeg = driftDeg

        val gravityAnomaly = gNorm < MIN_GRAVITY_MS2 || gNorm > MAX_GRAVITY_MS2
        val unbiased = if (isRawAccelPath) linearAccel else linearAccel - accelBias
        val normalAccel = abs(unbiased.dot(liveNormal))

        if (state == SurfaceCalibrationState.SURFACE_TOO_STEEP) {
            calibratedTiltDeg = effectiveLiveTilt
            resetVelocity()
            resetFilters()
            trySurfaceLanding(
                timestampNs = timestampNs,
                liveNormal = liveNormal,
                effectiveLiveTilt = effectiveLiveTilt,
                maxTiltAllowed = maxTiltAllowed,
                sampleAccel = totalAccelOrLinear,
                gNorm = gNorm,
                normalAccel = normalAccel,
                isRawAccelPath = isRawAccelPath
            )
            return null
        }

        val liftTiltDeg = if (profile == SurfaceProfile.ADAPTIVE) 28f else 22f
        val sustainedLiftThr = maxOf(GENTLE_LIFT_NORMAL_ACCEL_MS2, 4.5f * restStdA)
        if (normalAccel > sustainedLiftThr) {
            liftNormalStreak++
        } else {
            liftNormalStreak = 0
        }
        val isLiftedNow = gravityAnomaly ||
            normalAccel > LIFT_NORMAL_ACCEL_MS2 ||
            liftNormalStreak >= GENTLE_LIFT_STREAK ||
            driftDeg > liftTiltDeg

        if (state == SurfaceCalibrationState.LIFTED || state == SurfaceCalibrationState.TILT_DRIFTED) {
            resetVelocity()
            resetFilters()
            if (isLiftedNow && (gravityAnomaly || normalAccel > LIFT_NORMAL_ACCEL_MS2 || liftNormalStreak >= GENTLE_LIFT_STREAK)) {
                resetLandingDetector()
                updateDiagnostics(0f)
                return null
            }
            trySurfaceLanding(
                timestampNs = timestampNs,
                liveNormal = liveNormal,
                effectiveLiveTilt = effectiveLiveTilt,
                maxTiltAllowed = maxTiltAllowed,
                sampleAccel = totalAccelOrLinear,
                gNorm = gNorm,
                normalAccel = normalAccel,
                isRawAccelPath = isRawAccelPath
            )
            return null
        }

        if (isLiftedNow) {
            handleLiftDetected(isSteepDrift = !gravityAnomaly && driftDeg > liftTiltDeg)
            return null
        }

        if (driftDeg > driftWarningDeg) {
            if (driftStartNs == 0L) {
                driftStartNs = timestampNs
            } else if (timestampNs - driftStartNs >= DRIFT_SUSTAIN_NS) {
                resetVelocity()
                resetFilters()
                resetLandingDetector()
                state = SurfaceCalibrationState.TILT_DRIFTED
                updateDiagnostics(0f)
            }
            return null
        } else {
            driftStartNs = 0L
        }

        if (abs(diagnostics.liveDriftDeg - driftDeg) > 0.8f || diagnostics.state != state) {
            updateDiagnostics(1f)
        }

        // Reject brief spike right after tapping screen buttons
        if (timestampNs < suppressUntilNs) {
            velX = 0f
            velY = 0f
            lastVelX = 0f
            lastVelY = 0f
            phase = MotionPhase.IDLE
            lastPhase = MotionPhase.IDLE
            resetFilters()
            return null
        }

        // Reject fast flat-desk spinning
        if (liveYawRateRadS > YAW_SUPPRESS_RAD_S) {
            val yawDamp = exp(-dtSec / 0.015f)
            velX *= yawDamp
            velY *= yawDamp
            lastVelX = velX
            lastVelY = velY
            return null
        }

        // Project onto LIVE orthonormal tangent plane
        val (liveRight, liveForward) = buildTangentBasis(liveNormal)
        val rawAxSurf = unbiased.dot(liveRight)
        val rawAySurf = unbiased.dot(liveForward)
        lastSurfAx = rawAxSurf
        lastSurfAy = rawAySurf

        // Layer 3: 3-sample median filter (deletes 1-2 sample snag spikes) + 2nd-order Butterworth LPF
        val mx: Float
        val my: Float
        if (medCount < 2) {
            mx = rawAxSurf
            my = rawAySurf
            medAx2 = medAx1
            medAx1 = rawAxSurf
            medAy2 = medAy1
            medAy1 = rawAySurf
            medCount++
        } else {
            mx = median3(rawAxSurf, medAx1, medAx2)
            my = median3(rawAySurf, medAy1, medAy2)
            medAx2 = medAx1
            medAx1 = rawAxSurf
            medAy2 = medAy1
            medAy1 = rawAySurf
        }

        val fs = (1f / dtSec).coerceIn(25f, 500f)
        lpfX.configure(fs, lpfCutoffHz)
        lpfY.configure(fs, lpfCutoffHz)
        val axFilt = lpfX.filter(mx).coerceIn(-MAX_PLANAR_ACCEL_MS2, MAX_PLANAR_ACCEL_MS2)
        val ayFilt = lpfY.filter(my).coerceIn(-MAX_PLANAR_ACCEL_MS2, MAX_PLANAR_ACCEL_MS2)

        val ax = softCore(axFilt, adaptiveDeadzone)
        val ay = softCore(ayFilt, adaptiveDeadzone)

        // Screen-space signs: +X -> cursor RIGHT (+dx), +Y (forward) -> cursor UP (-dy)
        val accX = ax
        val accY = -ay

        // Layer 4: Stroke-aware state machine (IDLE / STROKE_ACTIVE / BRAKE_SETTLE)
        if (isStationaryRaw) {
            stationaryDurationNs += (dtSec * 1_000_000_000f).toLong()
            if (phase == MotionPhase.STROKE_ACTIVE && strokeDirLatched && hypot(velX, velY) > STROKE_LATCH_SPEED_MS) {
                // Cruise went quiet before braking: arm BRAKE_SETTLE so upcoming brake pulse cannot invert
                blockedDirX = -strokeDirX
                blockedDirY = -strokeDirY
                velX = 0f
                velY = 0f
                lastVelX = 0f
                lastVelY = 0f
                strokeDirLatched = false
                brakeQuietStreak = 0
                whipDurationNs = 0L
                phase = MotionPhase.BRAKE_SETTLE
                resetFilters()
                onStoppedOrLifted?.invoke()
            } else if (phase == MotionPhase.STROKE_ACTIVE) {
                velX = 0f
                velY = 0f
                lastVelX = 0f
                lastVelY = 0f
                strokeDirLatched = false
                brakeQuietStreak = 0
                whipDurationNs = 0L
                phase = MotionPhase.IDLE
                resetFilters()
                onStoppedOrLifted?.invoke()
            } else if (phase == MotionPhase.BRAKE_SETTLE && stationaryDurationNs >= BRAKE_SETTLE_IDLE_NS) {
                phase = MotionPhase.IDLE
                blockedDirX = 0f
                blockedDirY = 0f
            }
            lastPhase = phase

            // Slowly refine gyro bias and virtual accel bias during true stillness
            if (stationaryDurationNs >= GYRO_BIAS_TRIM_START_NS) {
                val trimAlpha = 1f - exp(-dtSec / GYRO_BIAS_TRIM_TAU_SEC)
                if (hasGyroSample && liveGyroMagRadS < 0.08f) {
                    gyroBias = gyroBias * (1f - trimAlpha) + latestRawGyroSample * trimAlpha
                }
                if (!isRawAccelPath) {
                    accelBias = accelBias * (1f - trimAlpha) + linearAccel * trimAlpha
                }
                if (profile == SurfaceProfile.ADAPTIVE && driftDeg < ADAPTIVE_DRIFT_WARNING_DEG) {
                    val macroAlpha = 1f - exp(-dtSec / 0.65f)
                    macroNormal = (macroNormal * (1f - macroAlpha) + liveNormal * macroAlpha).normalized()
                }
            }
            return null
        }

        stationaryDurationNs = 0L

        if (!active) {
            resetVelocity()
            resetFilters()
            return null
        }

        when (phase) {
            MotionPhase.IDLE -> {
                phase = MotionPhase.STROKE_ACTIVE
                strokeDirLatched = false
                velX = 0f
                velY = 0f
            }

            MotionPhase.BRAKE_SETTLE -> {
                val projOnBlocked = accX * blockedDirX + accY * blockedDirY
                if (projOnBlocked < BRAKE_RELEASE_ACCEL_MS2) {
                    brakeQuietStreak++
                    whipDurationNs = 0L
                    if (brakeQuietStreak >= BRAKE_RELEASE_SAMPLES) {
                        phase = MotionPhase.STROKE_ACTIVE
                        strokeDirLatched = false
                        brakeQuietStreak = 0
                    } else {
                        lastPhase = phase
                        return null
                    }
                } else {
                    brakeQuietStreak = 0
                    if (projOnBlocked > WHIP_REVERSAL_ACCEL_MS2 && lastRawAccelVar > exitAccelVarThr) {
                        whipDurationNs += (dtSec * 1_000_000_000f).toLong()
                        if (whipDurationNs >= WHIP_REVERSAL_HOLD_NS) {
                            // Deliberate continuous whip reversal (no pause)
                            phase = MotionPhase.STROKE_ACTIVE
                            strokeDirX = blockedDirX
                            strokeDirY = blockedDirY
                            strokeDirLatched = true
                            whipDurationNs = 0L
                        } else {
                            lastPhase = phase
                            return null
                        }
                    } else {
                        whipDurationNs = 0L
                        lastPhase = phase
                        return null
                    }
                }
            }

            MotionPhase.STROKE_ACTIVE -> Unit
        }

        // Integrate STROKE_ACTIVE velocity with long tau (1.8 s), asymmetric braking (1.20x),
        // and orthogonal cross-axis damping (tau = 0.10 s)
        val dotAV = accX * velX + accY * velY
        val isBraking = dotAV < 0f && (velX * velX + velY * velY) > 1e-5f
        val brakeBoost = if (isBraking) ASYMMETRIC_BRAKE_GAIN else 1.0f

        val dvx = accX * dtSec * brakeBoost
        val dvy = accY * dtSec * brakeBoost

        // Orthogonal cross-axis damping kills Y bleed during horizontal drags while preserving curves
        val absVx = abs(velX)
        val absVy = abs(velY)
        val absAx = abs(accX)
        val absAy = abs(accY)
        val orthoDamp = exp(-dtSec / ORTHO_DAMP_TAU_SEC)
        var nextVx = velX + dvx
        var nextVy = velY + dvy
        if (absVx > 3f * absVy && absAy < 0.25f * maxOf(absAx, 0.05f)) {
            nextVy *= orthoDamp
        } else if (absVy > 3f * absVx && absAx < 0.25f * maxOf(absAy, 0.05f)) {
            nextVx *= orthoDamp
        }

        // Long active velocity bleed (1.8 s) keeps travel consistent across 200 ms and 700 ms strokes
        val bleed = exp(-dtSec / ACTIVE_BLEED_TAU_SEC)
        nextVx *= bleed
        nextVy *= bleed

        // Latch primary stroke direction once speed clears onset
        val speedBefore = hypot(velX, velY)
        if (!strokeDirLatched && hypot(nextVx, nextVy) > STROKE_LATCH_SPEED_MS) {
            val sp = hypot(nextVx, nextVy)
            strokeDirX = nextVx / sp
            strokeDirY = nextVy / sp
            strokeDirLatched = true
        }

        // Waveform-gated zero-crossing into BRAKE_SETTLE
        if (strokeDirLatched && speedBefore > 0.002f) {
            val projNew = nextVx * strokeDirX + nextVy * strokeDirY
            if (projNew <= 0f) {
                blockedDirX = -strokeDirX
                blockedDirY = -strokeDirY
                strokeDirLatched = false
                brakeQuietStreak = 0
                whipDurationNs = 0L
                velX = 0f
                velY = 0f
                lastVelX = 0f
                lastVelY = 0f
                phase = MotionPhase.BRAKE_SETTLE
                lastPhase = phase
                onStoppedOrLifted?.invoke()
                return null
            }
        }

        velX = nextVx.coerceIn(-MAX_VELOCITY_MS, MAX_VELOCITY_MS)
        velY = nextVy.coerceIn(-MAX_VELOCITY_MS, MAX_VELOCITY_MS)
        lastVelX = velX
        lastVelY = velY
        lastPhase = phase

        val speed = hypot(velX, velY)
        if (speed < 0.001f) return null

        // Physical DPI-anchored output counts (with mild capped acceleration if enabled)
        val countsPerMeter = (dpi / 0.0254f) * DESK_SCALE_FACTOR
        val accelGain = if (accelerationEnabled) {
            1.0f + min(speed, 0.8f) * 0.35f
        } else {
            1.0f
        }
        val dx = velX * dtSec * countsPerMeter * accelGain
        val dy = velY * dtSec * countsPerMeter * accelGain

        return if (abs(dx) > 0.02f || abs(dy) > 0.02f) dx to dy else null
    }

    private fun pushShoeSample(ax: Float, ay: Float, az: Float, g2: Float) {
        shoeAx[shoeIdx] = ax
        shoeAy[shoeIdx] = ay
        shoeAz[shoeIdx] = az
        shoeG2[shoeIdx] = g2
        shoeIdx = (shoeIdx + 1) % SHOE_WINDOW
        if (shoeCount < SHOE_WINDOW) shoeCount++
    }

    private fun computeShoeStats(): Pair<Float, Float> {
        if (shoeCount == 0) return 0f to 0f
        var mx = 0f
        var my = 0f
        var mz = 0f
        var mg = 0f
        for (i in 0 until shoeCount) {
            mx += shoeAx[i]
            my += shoeAy[i]
            mz += shoeAz[i]
            mg += shoeG2[i]
        }
        val inv = 1f / shoeCount
        mx *= inv
        my *= inv
        mz *= inv
        mg *= inv

        var vx = 0f
        var vy = 0f
        var vz = 0f
        for (i in 0 until shoeCount) {
            val dx = shoeAx[i] - mx
            val dy = shoeAy[i] - my
            val dz = shoeAz[i] - mz
            vx += dx * dx
            vy += dy * dy
            vz += dz * dz
        }
        return ((vx + vy + vz) * inv) to mg
    }

    private fun updateShoeHysteresis(rawVar: Float, gyroEnergy: Float, @Suppress("UNUSED_PARAMETER") lin2dMag: Float) {
        if (isStationaryRaw) {
            // Strictly gravity-independent raw-sensor exit: prevents estG convergence oscillation loop!
            if (liveGyroMagRadS > EXIT_GYRO_RAD_S) {
                isStationaryRaw = false
                zuptEnterStreak = 0
                zuptExitStreak = 0
            } else if (rawVar > exitAccelVarThr) {
                zuptExitStreak++
                if (zuptExitStreak >= ZUPT_EXIT_SAMPLES) {
                    isStationaryRaw = false
                    zuptEnterStreak = 0
                    zuptExitStreak = 0
                }
            } else {
                zuptExitStreak = 0
            }
        } else {
            val enterTrig = shoeCount >= SHOE_WINDOW &&
                rawVar < enterAccelVarThr &&
                gyroEnergy < enterGyroEnergyThr
            if (enterTrig) {
                zuptEnterStreak++
                if (zuptEnterStreak >= ZUPT_ENTER_SAMPLES) {
                    isStationaryRaw = true
                    zuptEnterStreak = 0
                    zuptExitStreak = 0
                }
            } else {
                zuptEnterStreak = 0
            }
        }
        lastZuptActive = isStationaryRaw
    }

    private fun collectCalibrationSample(
        sampleGravityDir: Vec3,
        gNorm: Float,
        sampleAccel: Vec3,
        timestampNs: Long,
        isRawAccelPath: Boolean
    ) {
        if (calStartNs == 0L) calStartNs = timestampNs
        val gravityOk = gNorm in MIN_GRAVITY_MS2..MAX_GRAVITY_MS2

        val firstG = calAccelSamples.firstOrNull()?.normalized()
        val movedDuringCal = firstG != null && isRawAccelPath && angleBetweenDeg(sampleGravityDir, firstG) > CAL_MAX_ANGLE_SPREAD_DEG
        val accelMag = if (isRawAccelPath) {
            val refNorm = calAccelSamples.firstOrNull()?.norm() ?: gNorm
            abs(sampleAccel.norm() - refNorm)
        } else {
            sampleAccel.norm()
        }

        if (!gravityOk || accelMag > CAL_MAX_ACCEL_MS2 || movedDuringCal) {
            calUnstableCount++
            if (calUnstableCount >= 3) {
                calAccelSamples.clear()
                calGyroSamples.clear()
                calStartNs = timestampNs
                state = SurfaceCalibrationState.HOLD_STILL
                updateDiagnostics(0f)
            }
            return
        }

        calUnstableCount = 0
        state = SurfaceCalibrationState.CALIBRATING
        calAccelSamples.add(sampleAccel)

        val elapsedNs = (timestampNs - calStartNs).coerceAtLeast(0L)
        val countProgress = calAccelSamples.size.toFloat() / MIN_CALIBRATION_SAMPLES.toFloat()
        val timeProgress = elapsedNs.toFloat() / CALIBRATION_DURATION_NS.toFloat()
        val progress = minOf(countProgress, timeProgress).coerceIn(0f, 1f)

        if (calAccelSamples.size < MIN_CALIBRATION_SAMPLES || elapsedNs < CALIBRATION_DURATION_NS) {
            updateDiagnostics(progress)
            return
        }

        var avgA = Vec3()
        for (s in calAccelSamples) avgA += s
        val meanA = avgA * (1f / calAccelSamples.size)
        val normal = if (isRawAccelPath) meanA.normalized() else sampleGravityDir

        val maxTiltAllowed = if (profile == SurfaceProfile.ADAPTIVE) MAX_ADAPTIVE_TILT_DEG else MAX_DESK_TILT_DEG
        val tiltDeg = angleBetweenDeg(normal, Vec3(0f, 0f, 1f))
        val effectiveTilt = if (normal.z >= 0f) tiltDeg else 180f - tiltDeg
        if (effectiveTilt > maxTiltAllowed || normal.z < 0.20f) {
            calAccelSamples.clear()
            calGyroSamples.clear()
            calStartNs = 0L
            calibratedTiltDeg = effectiveTilt
            state = SurfaceCalibrationState.SURFACE_TOO_STEEP
            updateDiagnostics(0f)
            return
        }

        // Compute per-device 3-axis raw resting variance with 85% trimming so a single
        // finger-lift/button-release sample during calibration cannot inflate ZUPT thresholds.
        val accelSqDists = FloatArray(calAccelSamples.size) { i ->
            val d = calAccelSamples[i] - meanA
            d.x * d.x + d.y * d.y + d.z * d.z
        }
        accelSqDists.sort()
        val trimCount = (accelSqDists.size * 85 / 100).coerceAtLeast(1)
        var varSum3 = 0f
        for (i in 0 until trimCount) varSum3 += accelSqDists[i]
        val measuredRestVar = varSum3 / trimCount
        val measuredStdA = sqrt(measuredRestVar / 3f)

        var measuredGyroVar = 0.00005f
        if (calGyroSamples.size >= 6) {
            var avgW = Vec3()
            for (w in calGyroSamples) avgW += w
            val meanW = avgW * (1f / calGyroSamples.size)
            val gyroSqDists = FloatArray(calGyroSamples.size) { i ->
                val d = calGyroSamples[i] - meanW
                d.x * d.x + d.y * d.y + d.z * d.z
            }
            gyroSqDists.sort()
            val gTrimCount = (gyroSqDists.size * 85 / 100).coerceAtLeast(1)
            var wVarSum = 0f
            for (i in 0 until gTrimCount) wVarSum += gyroSqDists[i]
            gyroBias = meanW
            measuredGyroVar = wVarSum / gTrimCount
        }

        restAccelVar = measuredRestVar
        restGyroVar = measuredGyroVar
        restStdA = measuredStdA

        enterAccelVarThr = maxOf(0.0006f, 3.0f * restAccelVar)
        exitAccelVarThr = maxOf(0.0020f, 6.0f * restAccelVar)
        enterGyroEnergyThr = maxOf(0.0004f, 6.0f * restGyroVar)
        exitLinMagThr = maxOf(0.085f, 8f * restStdA)
        adaptiveDeadzone = maxOf(0.028f, 3.2f * restStdA).coerceAtMost(0.30f)

        macroNormal = normal
        if (isRawAccelPath) {
            restGravityVec = meanA
            calibratedGravityMag = meanA.norm().coerceIn(MIN_GRAVITY_MS2, MAX_GRAVITY_MS2)
            accelBias = Vec3()
        } else {
            accelBias = meanA
        }

        calibratedTiltDeg = effectiveTilt
        lastDriftDeg = 0f
        driftStartNs = 0L
        liftNormalStreak = 0
        resetLandingDetector()
        resetShoeWindow()
        resetFilters()
        resetVelocity()
        calAccelSamples.clear()
        calGyroSamples.clear()
        calStartNs = 0L

        state = SurfaceCalibrationState.CALIBRATED
        updateDiagnostics(1f)
    }

    private fun handleLiftDetected(isSteepDrift: Boolean) {
        resetVelocity()
        resetFilters()
        resetLandingDetector()
        state = if (isSteepDrift) SurfaceCalibrationState.TILT_DRIFTED else SurfaceCalibrationState.LIFTED
        updateDiagnostics(0f)
    }

    /**
     * 4-gate Air-vs-Surface landing detector (strictly O(1), zero heap allocations).
     * Never recalibrates in mid-air: requires surface-level accel & gyro stillness (well below
     * physiological hand tremor), valid 1g gravity, surface-plausible tilt, and an unbroken
     * 280 ms dwell before silently re-anchoring to the new surface plane.
     */
    private fun trySurfaceLanding(
        timestampNs: Long,
        liveNormal: Vec3,
        effectiveLiveTilt: Float,
        maxTiltAllowed: Float,
        sampleAccel: Vec3,
        gNorm: Float,
        normalAccel: Float,
        isRawAccelPath: Boolean
    ) {
        val landAccelVarThr = maxOf(LAND_ACCEL_VAR_FLOOR, 3.0f * restAccelVar)
        val landGyroEnergyThr = maxOf(LAND_GYRO_ENERGY_FLOOR, 4.0f * restGyroVar)

        val accelQuiet = if (isRawAccelPath) {
            shoeCount >= SHOE_WINDOW && lastRawAccelVar < landAccelVarThr
        } else {
            shoeCount >= SHOE_WINDOW && lastRawAccelVar < landAccelVarThr && normalAccel < LAND_VIRTUAL_NORMAL_MS2
        }
        val gyroQuiet = !hasGyroSample || lastGyroEnergy < landGyroEnergyThr
        val gravityOk = if (isRawAccelPath) {
            abs(gNorm - calibratedGravityMag) < LAND_GRAVITY_TOL_MS2 && gNorm in MIN_GRAVITY_MS2..MAX_GRAVITY_MS2
        } else {
            gNorm in MIN_GRAVITY_MS2..MAX_GRAVITY_MS2
        }
        val orientationOk = effectiveLiveTilt <= maxTiltAllowed && liveNormal.z >= LAND_MIN_NORMAL_Z

        if (!accelQuiet || !gyroQuiet || !gravityOk || !orientationOk) {
            if (hasLandAnchor) {
                resetLandingDetector()
                updateDiagnostics(0f)
            }
            return
        }

        if (!hasLandAnchor) {
            landAnchorNormal = liveNormal
            hasLandAnchor = true
            landStartNs = timestampNs
            landSampleCount = 1
            landSumAx = sampleAccel.x
            landSumAy = sampleAccel.y
            landSumAz = sampleAccel.z
            updateDiagnostics(0f)
            return
        }

        if (angleBetweenDeg(liveNormal, landAnchorNormal) > LAND_MAX_ANGLE_SWAY_DEG) {
            resetLandingDetector()
            updateDiagnostics(0f)
            return
        }

        landSampleCount++
        landSumAx += sampleAccel.x
        landSumAy += sampleAccel.y
        landSumAz += sampleAccel.z

        val heldNs = (timestampNs - landStartNs).coerceAtLeast(0L)
        val progress = (heldNs.toFloat() / SURFACE_LAND_HOLD_NS.toFloat()).coerceIn(0f, 1f)
        if (heldNs < SURFACE_LAND_HOLD_NS || landSampleCount < MIN_LAND_SAMPLES) {
            updateDiagnostics(progress)
            return
        }

        // Unbroken surface contact confirmed! Silently re-anchor straight to the new plane.
        val inv = 1f / landSampleCount
        val meanSample = Vec3(landSumAx * inv, landSumAy * inv, landSumAz * inv)
        if (isRawAccelPath) {
            restGravityVec = meanSample
            calibratedGravityMag = meanSample.norm().coerceIn(MIN_GRAVITY_MS2, MAX_GRAVITY_MS2)
            macroNormal = meanSample.normalized()
            accelBias = Vec3()
        } else {
            macroNormal = liveNormal
        }
        val landedTilt = angleBetweenDeg(macroNormal, Vec3(0f, 0f, 1f))
        calibratedTiltDeg = if (macroNormal.z >= 0f) landedTilt else 180f - landedTilt
        lastDriftDeg = 0f
        driftStartNs = 0L
        liftNormalStreak = 0
        resetLandingDetector()
        resetShoeWindow()
        resetFilters()
        resetVelocity()
        state = SurfaceCalibrationState.CALIBRATED
        updateDiagnostics(1f)
    }

    private fun buildTangentBasis(normal: Vec3): Pair<Vec3, Vec3> {
        val rawRight = Vec3(1f, 0f, 0f)
        var rightProj = rawRight - normal * rawRight.dot(normal)
        if (rightProj.norm() < 0.2f) {
            val alt = Vec3(0f, 0f, 1f)
            rightProj = alt - normal * alt.dot(normal)
        }
        val right = rightProj.normalized()
        var forward = normal.cross(right).normalized()
        if (forward.dot(Vec3(0f, 1f, 0f)) < 0f) {
            forward = -forward
        }
        return right to forward
    }

    private operator fun Vec3.unaryMinus() = Vec3(-x, -y, -z)

    private fun updateDiagnostics(progress: Float) {
        val hint = when (state) {
            SurfaceCalibrationState.NO_SENSORS -> "No accelerometer detected"
            SurfaceCalibrationState.UNCALIBRATED -> "Rest phone to calibrate"
            SurfaceCalibrationState.CALIBRATING -> "Calibrating…"
            SurfaceCalibrationState.HOLD_STILL -> "Hold still on surface"
            SurfaceCalibrationState.CALIBRATED -> "Surface ready"
            SurfaceCalibrationState.LIFTED -> "Lifted — set down to resume"
            SurfaceCalibrationState.TILT_DRIFTED -> "Rest on surface to recalibrate"
            SurfaceCalibrationState.SURFACE_TOO_STEEP -> "Too steep — lay flatter or use Air"
        }
        diagnostics = SurfaceDiagnostics(
            state = state,
            calibratedTiltDeg = calibratedTiltDeg,
            liveDriftDeg = lastDriftDeg,
            statusHint = hint,
            calibrationProgress = progress
        )
    }

    companion object {
        private const val MIN_CALIBRATION_SAMPLES = 16
        private const val CALIBRATION_DURATION_NS = 220_000_000L
        private const val MAX_ADAPTIVE_TILT_DEG = 65f
        private const val MAX_DESK_TILT_DEG = 45f
        private const val CAL_MAX_ANGLE_SPREAD_DEG = 4.0f
        private const val CAL_MAX_ACCEL_MS2 = 0.75f
        private const val MIN_GRAVITY_MS2 = 7.2f
        private const val MAX_GRAVITY_MS2 = 12.6f

        private const val ADAPTIVE_DRIFT_WARNING_DEG = 18.0f
        private const val DESK_DRIFT_WARNING_DEG = 8.0f
        private const val LIFT_NORMAL_ACCEL_MS2 = 1.35f
        private const val GENTLE_LIFT_NORMAL_ACCEL_MS2 = 0.55f
        private const val GENTLE_LIFT_STREAK = 3
        private const val DRIFT_SUSTAIN_NS = 350_000_000L

        // 4-gate Air-vs-Surface landing detector constants (rejects mid-air hand tremor)
        private const val SURFACE_LAND_HOLD_NS = 280_000_000L
        private const val MIN_LAND_SAMPLES = 10
        private const val LAND_ACCEL_VAR_FLOOR = 0.0005f
        private const val LAND_GYRO_ENERGY_FLOOR = 0.00018f
        private const val LAND_GRAVITY_TOL_MS2 = 0.25f
        private const val LAND_VIRTUAL_NORMAL_MS2 = 0.12f
        private const val LAND_MIN_NORMAL_Z = 0.30f
        private const val LAND_MAX_ANGLE_SWAY_DEG = 1.5f

        // Layer 1: Zero-poisoning gravity adaptation constants
        private const val REST_GRAVITY_HOLD_NS = 60_000_000L
        private const val REST_GRAVITY_TAU_SEC = 0.07f
        private const val CONTINUOUS_MOTION_BACKSTOP_NS = 3_500_000_000L
        private const val BACKSTOP_GRAVITY_TAU_SEC = 10.0f
        private const val GYRO_BIAS_TRIM_START_NS = 150_000_000L
        private const val GYRO_BIAS_TRIM_TAU_SEC = 2.0f

        // Layer 2: Hysteresis SHOE ZUPT constants
        private const val SHOE_WINDOW = 6
        private const val ZUPT_ENTER_SAMPLES = 4
        private const val ZUPT_EXIT_SAMPLES = 2
        private const val EXIT_GYRO_RAD_S = 0.08f

        // Layer 3: Pre-filter clamp
        private const val MAX_PLANAR_ACCEL_MS2 = 3.0f
        private const val BUTTON_SUPPRESS_NS = 70_000_000L
        private const val YAW_SUPPRESS_RAD_S = 0.70f

        // Layer 4: Stroke-aware integrator constants
        private const val ACTIVE_BLEED_TAU_SEC = 1.8f
        private const val ORTHO_DAMP_TAU_SEC = 0.10f
        private const val ASYMMETRIC_BRAKE_GAIN = 1.20f
        private const val BRAKE_SETTLE_IDLE_NS = 160_000_000L
        private const val STROKE_LATCH_SPEED_MS = 0.005f
        private const val BRAKE_RELEASE_ACCEL_MS2 = 0.06f
        private const val BRAKE_RELEASE_SAMPLES = 3
        private const val WHIP_REVERSAL_ACCEL_MS2 = 0.45f
        private const val WHIP_REVERSAL_HOLD_NS = 65_000_000L
        private const val MAX_VELOCITY_MS = 2.5f
        private const val DESK_SCALE_FACTOR = 0.14f

        fun median3(a: Float, b: Float, c: Float): Float {
            return if (a >= b) {
                if (b >= c) b else if (a >= c) c else a
            } else {
                if (a >= c) a else if (b >= c) c else b
            }
        }

        fun softCore(value: Float, deadzone: Float): Float {
            val a = abs(value)
            if (a <= deadzone) return 0f
            val excess = a - deadzone
            val ramp = excess / (excess + deadzone * 0.65f)
            return if (value >= 0f) excess * ramp else -excess * ramp
        }

        fun angleBetweenDeg(a: Vec3, b: Vec3): Float {
            val dot = (a.normalized().dot(b.normalized())).coerceIn(-1f, 1f)
            return Math.toDegrees(acos(dot.toDouble())).toFloat()
        }
    }
}

/**
 * Pure Kotlin drift-suppressed **Air Mouse (Gyroscope)** processor for mid-air pointing.
 */
class AirMouseMotionProcessor {
    @Volatile var dpi: Int = 1200
    @Volatile var accelerationEnabled: Boolean = true
    @Volatile var active: Boolean = false

    private var biasX: Float = 0f
    private var biasY: Float = 0f
    private var biasZ: Float = 0f
    private var calibrationSamples: Int = 0
    private var isCalibrating: Boolean = false

    private var lastGyroTimestampNs: Long = 0L
    private var stationaryFrames: Int = 0

    fun requestRecalibrate() {
        biasX = 0f
        biasY = 0f
        biasZ = 0f
        calibrationSamples = 0
        stationaryFrames = 0
        isCalibrating = true
    }

    fun reset() {
        lastGyroTimestampNs = 0L
        stationaryFrames = 0
    }

    fun processGyro(gx: Float, gy: Float, gz: Float, timestampNs: Long): Pair<Float, Float>? {
        if (isCalibrating) {
            biasX += gx
            biasY += gy
            biasZ += gz
            calibrationSamples++
            if (calibrationSamples >= CALIBRATION_SAMPLE_COUNT) {
                biasX /= calibrationSamples
                biasY /= calibrationSamples
                biasZ /= calibrationSamples
                isCalibrating = false
            }
            lastGyroTimestampNs = timestampNs
            return null
        }

        val prev = lastGyroTimestampNs
        lastGyroTimestampNs = timestampNs
        if (prev == 0L) return null
        val dtSec = ((timestampNs - prev) / 1_000_000_000f).coerceIn(0.001f, 0.05f)

        val cgx = gx - biasX
        val cgy = gy - biasY
        val cgz = gz - biasZ

        val mag = hypot(cgx, cgz)
        if (mag < GYRO_DEADZONE_RAD_S) {
            stationaryFrames++
            if (stationaryFrames > 10) {
                biasX = biasX * 0.992f + gx * 0.008f
                biasY = biasY * 0.992f + gy * 0.008f
                biasZ = biasZ * 0.992f + gz * 0.008f
            }
            return null
        }
        stationaryFrames = 0

        if (!active) return null

        val rawYaw = -(cgz + cgy * 0.35f)
        val rawPitch = -cgx

        val dpiScale = (dpi / 1200f) * BASE_GYRO_SENSITIVITY * dtSec
        var dx = rawYaw * dpiScale
        var dy = rawPitch * dpiScale

        if (accelerationEnabled) {
            val speed = hypot(dx, dy)
            val gain = (0.75f + sqrt(speed) * 0.22f).coerceIn(0.75f, 2.2f)
            dx *= gain
            dy *= gain
        }

        return if (abs(dx) > 0.02f || abs(dy) > 0.02f) dx to dy else null
    }

    val calibrating: Boolean
        get() = isCalibrating

    companion object {
        private const val CALIBRATION_SAMPLE_COUNT = 28
        private const val GYRO_DEADZONE_RAD_S = 0.028f
        private const val BASE_GYRO_SENSITIVITY = 460f
    }
}

/**
 * Android sensor host unifying:
 *  - [MouseTrackingMode.SURFACE] (default): causal 1-sample gyro-accel synchronized 6-DOF engine
 *  - [MouseTrackingMode.AIR]: gyroscope yaw/pitch mid-air pointing
 *  - Built-in 1-tap CSV trace logger (`imu_trace.csv`) for real-device v5 diagnostics
 */
class AirMouseSensorEngine(
    context: Context,
    private val onDelta: (dx: Float, dy: Float) -> Unit,
    private val onStoppedOrLifted: () -> Unit = {}
) : SensorEventListener {

    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val rawAccelSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gravitySensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val linearAccelSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val traceLogger = ImuTraceLogger(context)

    val surfaceProcessor = SurfaceMouseProcessor().also {
        it.onStoppedOrLifted = onStoppedOrLifted
    }
    val airProcessor = AirMouseMotionProcessor()

    val hasGyroscope: Boolean = gyroSensor != null
    val hasSurfaceSensors: Boolean = rawAccelSensor != null || linearAccelSensor != null
    val hasAnyMotionSensor: Boolean = hasSurfaceSensors || hasGyroscope

    private val useRaw6DofPath: Boolean = rawAccelSensor != null

    // Causal 16-slot primitive ring buffer for gyro interpolation to exact accelerometer timestamps
    private val gyroBufTs = LongArray(GYRO_BUF_SIZE)
    private val gyroBufX = FloatArray(GYRO_BUF_SIZE)
    private val gyroBufY = FloatArray(GYRO_BUF_SIZE)
    private val gyroBufZ = FloatArray(GYRO_BUF_SIZE)
    private var gyroBufHead = 0
    private var gyroBufCount = 0

    // Single pending accelerometer sample awaiting causal gyro sample (gyroTs >= accelTs)
    private var hasPendingAccel = false
    private var pendingAccelTs = 0L
    private var pendingAx = 0f
    private var pendingAy = 0f
    private var pendingAz = 0f
    private var lastSyncedAccelTs = 0L

    @Volatile private var lastGyroX = 0f
    @Volatile private var lastGyroY = 0f
    @Volatile private var lastGyroZ = 0f

    private val _trackingMode = MutableStateFlow(if (hasGyroscope) MouseTrackingMode.AIR else MouseTrackingMode.SURFACE)
    val trackingMode: StateFlow<MouseTrackingMode> = _trackingMode.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _isCalibrating = MutableStateFlow(false)
    val isCalibrating: StateFlow<Boolean> = _isCalibrating.asStateFlow()

    private val _motionActive = MutableStateFlow(false)
    val motionActive: StateFlow<Boolean> = _motionActive.asStateFlow()

    private val _isRecordingTrace = MutableStateFlow(false)
    val isRecordingTrace: StateFlow<Boolean> = _isRecordingTrace.asStateFlow()

    private val _surfaceDiagnostics = MutableStateFlow(
        if (hasSurfaceSensors) SurfaceDiagnostics()
        else SurfaceDiagnostics(
            state = SurfaceCalibrationState.NO_SENSORS,
            statusHint = "No accelerometer detected"
        )
    )
    val surfaceDiagnostics: StateFlow<SurfaceDiagnostics> = _surfaceDiagnostics.asStateFlow()

    fun toggleTraceRecording(): File? {
        return if (_isRecordingTrace.value) {
            val file = traceLogger.stop()
            _isRecordingTrace.value = false
            file
        } else {
            val file = traceLogger.start()
            _isRecordingTrace.value = true
            file
        }
    }

    fun setTrackingMode(mode: MouseTrackingMode) {
        val resolved = if (mode == MouseTrackingMode.AIR && !hasGyroscope) {
            MouseTrackingMode.SURFACE
        } else {
            mode
        }
        if (_trackingMode.value == resolved) return
        _trackingMode.value = resolved
        resetSyncBuffers()
        surfaceProcessor.resetVelocity()
        airProcessor.reset()
        recalibrate()
    }

    private fun resetSyncBuffers() {
        gyroBufHead = 0
        gyroBufCount = 0
        hasPendingAccel = false
        pendingAccelTs = 0L
        lastSyncedAccelTs = 0L
    }

    fun start() {
        val manager = sensorManager ?: return
        if (_isRunning.value) return
        resetSyncBuffers()
        surfaceProcessor.requestRecalibrate()
        airProcessor.requestRecalibrate()
        _isCalibrating.value = true
        _surfaceDiagnostics.value = surfaceProcessor.diagnostics

        val periodUs = SENSOR_PERIOD_US
        if (useRaw6DofPath && rawAccelSensor != null) {
            manager.registerListener(this, rawAccelSensor, periodUs)
        } else {
            if (gravitySensor != null) {
                manager.registerListener(this, gravitySensor, periodUs)
            }
            if (linearAccelSensor != null) {
                manager.registerListener(this, linearAccelSensor, periodUs)
            }
        }
        if (gyroSensor != null) {
            manager.registerListener(this, gyroSensor, periodUs)
        }
        _isRunning.value = true
    }

    fun stop() {
        if (_isRecordingTrace.value) {
            traceLogger.stop()
            _isRecordingTrace.value = false
        }
        sensorManager?.unregisterListener(this)
        resetSyncBuffers()
        surfaceProcessor.active = false
        airProcessor.active = false
        surfaceProcessor.resetVelocity()
        airProcessor.reset()
        _motionActive.value = false
        _isRunning.value = false
        _isCalibrating.value = false
    }

    fun setClutchEngaged(engaged: Boolean) {
        surfaceProcessor.active = engaged
        airProcessor.active = engaged
        _motionActive.value = engaged
        if (!engaged) {
            surfaceProcessor.resetVelocity()
            airProcessor.reset()
        }
    }

    fun notifyButtonInteraction() {
        surfaceProcessor.notifyButtonInteraction()
    }

    fun recalibrate() {
        surfaceProcessor.requestRecalibrate()
        airProcessor.requestRecalibrate()
        _isCalibrating.value = true
        _surfaceDiagnostics.value = surfaceProcessor.diagnostics
    }

    fun updateTuning(
        dpi: Int,
        acceleration: Boolean,
        profile: SurfaceProfile,
        smoothing: Float
    ) {
        surfaceProcessor.dpi = dpi
        surfaceProcessor.accelerationEnabled = acceleration
        surfaceProcessor.profile = profile
        surfaceProcessor.smoothing = smoothing
        airProcessor.dpi = dpi
        airProcessor.accelerationEnabled = acceleration
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                if (useRaw6DofPath && _trackingMode.value == MouseTrackingMode.SURFACE) {
                    val ax = event.values[0]
                    val ay = event.values[1]
                    val az = event.values[2]
                    val ts = event.timestamp

                    if (!hasGyroscope) {
                        processAndLogRawAccel(ts, ax, ay, az, 0f, 0f, 0f, 0L)
                        return
                    }

                    // Flush any prior pending sample if a new accel beat the gyro callback
                    if (hasPendingAccel) {
                        flushPendingAccelWithLatestGyro()
                    }

                    hasPendingAccel = true
                    pendingAccelTs = ts
                    pendingAx = ax
                    pendingAy = ay
                    pendingAz = az

                    // If we already have a gyro sample at or after ts, process immediately with zero extra wait
                    if (gyroBufCount > 0) {
                        val newestIdx = (gyroBufHead - 1 + GYRO_BUF_SIZE) % GYRO_BUF_SIZE
                        if (gyroBufTs[newestIdx] >= ts) {
                            flushPendingAccelInterpolated(gyroBufTs[newestIdx])
                        }
                    }
                }
            }

            Sensor.TYPE_GRAVITY -> {
                if (!useRaw6DofPath) {
                    surfaceProcessor.updateGravity(event.values[0], event.values[1], event.values[2])
                }
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (!useRaw6DofPath && _trackingMode.value == MouseTrackingMode.SURFACE) {
                    val delta = surfaceProcessor.processLinearAccel(
                        ax = event.values[0],
                        ay = event.values[1],
                        az = event.values[2],
                        timestampNs = event.timestamp
                    )
                    publishSurfaceState()
                    if (delta != null) {
                        onDelta(delta.first, delta.second)
                    }
                }
            }

            Sensor.TYPE_GYROSCOPE -> {
                val gx = event.values[0]
                val gy = event.values[1]
                val gz = event.values[2]
                val ts = event.timestamp

                lastGyroX = gx
                lastGyroY = gy
                lastGyroZ = gz

                if (_trackingMode.value == MouseTrackingMode.AIR) {
                    surfaceProcessor.updateGyro(gx, gy, gz, ts)
                    val delta = airProcessor.processGyro(gx, gy, gz, ts)
                    if (_isCalibrating.value && !airProcessor.calibrating) {
                        _isCalibrating.value = false
                    }
                    if (delta != null) {
                        onDelta(delta.first, delta.second)
                    }
                    return
                }

                // Buffer gyro sample without mutating surface attitude directly
                gyroBufTs[gyroBufHead] = ts
                gyroBufX[gyroBufHead] = gx
                gyroBufY[gyroBufHead] = gy
                gyroBufZ[gyroBufHead] = gz
                gyroBufHead = (gyroBufHead + 1) % GYRO_BUF_SIZE
                if (gyroBufCount < GYRO_BUF_SIZE) gyroBufCount++

                if (hasPendingAccel && ts >= pendingAccelTs) {
                    flushPendingAccelInterpolated(ts)
                }
            }
        }
    }

    private fun flushPendingAccelInterpolated(triggerGyroTs: Long) {
        val targetTs = pendingAccelTs
        val ax = pendingAx
        val ay = pendingAy
        val az = pendingAz
        hasPendingAccel = false

        val dtSec = if (lastSyncedAccelTs > 0L) {
            ((targetTs - lastSyncedAccelTs) / 1_000_000_000f).coerceIn(0f, 0.05f)
        } else {
            0f
        }
        lastSyncedAccelTs = targetTs

        // Linearly interpolate gyro to exact accel timestamp
        var igx = lastGyroX
        var igy = lastGyroY
        var igz = lastGyroZ
        var bestSkewUs = abs(triggerGyroTs - targetTs) / 1_000L

        if (gyroBufCount >= 2) {
            var found = false
            for (k in 0 until gyroBufCount - 1) {
                val i1 = (gyroBufHead - 1 - k + GYRO_BUF_SIZE) % GYRO_BUF_SIZE
                val i0 = (gyroBufHead - 2 - k + GYRO_BUF_SIZE) % GYRO_BUF_SIZE
                val t0 = gyroBufTs[i0]
                val t1 = gyroBufTs[i1]
                if (targetTs in t0..t1 && t1 > t0) {
                    val u = (targetTs - t0).toFloat() / (t1 - t0).toFloat()
                    igx = gyroBufX[i0] + u * (gyroBufX[i1] - gyroBufX[i0])
                    igy = gyroBufY[i0] + u * (gyroBufY[i1] - gyroBufY[i0])
                    igz = gyroBufZ[i0] + u * (gyroBufZ[i1] - gyroBufZ[i0])
                    bestSkewUs = 0L // exact causal interpolation
                    found = true
                    break
                }
            }
            if (!found) {
                val newest = (gyroBufHead - 1 + GYRO_BUF_SIZE) % GYRO_BUF_SIZE
                igx = gyroBufX[newest]
                igy = gyroBufY[newest]
                igz = gyroBufZ[newest]
                bestSkewUs = abs(gyroBufTs[newest] - targetTs) / 1_000L
            }
        }

        surfaceProcessor.integrateGyroSynchronized(igx, igy, igz, dtSec)
        processAndLogRawAccel(targetTs, ax, ay, az, igx, igy, igz, bestSkewUs)
    }

    private fun flushPendingAccelWithLatestGyro() {
        val targetTs = pendingAccelTs
        val ax = pendingAx
        val ay = pendingAy
        val az = pendingAz
        hasPendingAccel = false

        val dtSec = if (lastSyncedAccelTs > 0L) {
            ((targetTs - lastSyncedAccelTs) / 1_000_000_000f).coerceIn(0f, 0.05f)
        } else {
            0f
        }
        lastSyncedAccelTs = targetTs

        val skewUs = if (gyroBufCount > 0) {
            val newest = (gyroBufHead - 1 + GYRO_BUF_SIZE) % GYRO_BUF_SIZE
            abs(gyroBufTs[newest] - targetTs) / 1_000L
        } else {
            0L
        }

        surfaceProcessor.integrateGyroSynchronized(lastGyroX, lastGyroY, lastGyroZ, dtSec)
        processAndLogRawAccel(targetTs, ax, ay, az, lastGyroX, lastGyroY, lastGyroZ, skewUs)
    }

    private fun processAndLogRawAccel(
        timestampNs: Long,
        ax: Float,
        ay: Float,
        az: Float,
        gx: Float,
        gy: Float,
        gz: Float,
        skewUs: Long
    ) {
        val delta = surfaceProcessor.processRawAccelerometer(ax, ay, az, timestampNs)
        publishSurfaceState()
        if (traceLogger.isRecording) {
            val lin = surfaceProcessor.lastLinAccel
            val estG = surfaceProcessor.lastRestGravityVec
            traceLogger.logSample(
                timestampNs = timestampNs,
                rawAx = ax,
                rawAy = ay,
                rawAz = az,
                gyroX = gx,
                gyroY = gy,
                gyroZ = gz,
                linAx = lin.x,
                linAy = lin.y,
                linAz = lin.z,
                axSurf = surfaceProcessor.lastSurfAx,
                aySurf = surfaceProcessor.lastSurfAy,
                velX = surfaceProcessor.lastVelX,
                velY = surfaceProcessor.lastVelY,
                dx = delta?.first ?: 0f,
                dy = delta?.second ?: 0f,
                zupt = surfaceProcessor.lastZuptActive,
                state = surfaceProcessor.diagnostics.state.name,
                estGx = estG.x,
                estGy = estG.y,
                estGz = estG.z,
                rawAccelVar = surfaceProcessor.lastRawAccelVar,
                gyroEnergy = surfaceProcessor.lastGyroEnergy,
                phase = surfaceProcessor.lastPhase.name,
                corrGain = surfaceProcessor.lastCorrGain,
                skewUs = skewUs
            )
        }
        if (delta != null) {
            onDelta(delta.first, delta.second)
        }
    }

    private fun publishSurfaceState() {
        val diag = surfaceProcessor.diagnostics
        if (diag != _surfaceDiagnostics.value) {
            _surfaceDiagnostics.value = diag
        }
        val calNow = diag.state == SurfaceCalibrationState.CALIBRATING ||
            diag.state == SurfaceCalibrationState.HOLD_STILL
        if (_isCalibrating.value != calNow) {
            _isCalibrating.value = calNow
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val SENSOR_PERIOD_US = 8_000
        private const val GYRO_BUF_SIZE = 16
    }
}
