package com.uncanny.polygamouse.data.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Pure Kotlin drift-suppressed motion processor (unit-testable) implementing:
 *  - Complementary gyroscope + linear acceleration fusion
 *  - Dead-zone zero-velocity update (ZUPT) bias calibration
 *  - DPI equivalent scaling (400-3200 DPI) and optional pointer acceleration
 */
class AirMouseMotionProcessor {
    @Volatile
    var dpi: Int = 1200

    @Volatile
    var accelerationEnabled: Boolean = true

    @Volatile
    var active: Boolean = false

    private var biasX: Float = 0f
    private var biasY: Float = 0f
    private var biasZ: Float = 0f
    private var calibrationSamples: Int = 0
    private var isCalibrating: Boolean = false

    private var velX: Float = 0f
    private var velY: Float = 0f
    private var lastGyroTimestampNs: Long = 0L
    private var lastAccelTimestampNs: Long = 0L
    private var stationaryFrames: Int = 0

    fun requestRecalibrate() {
        biasX = 0f
        biasY = 0f
        biasZ = 0f
        calibrationSamples = 0
        velX = 0f
        velY = 0f
        stationaryFrames = 0
        isCalibrating = true
    }

    fun reset() {
        velX = 0f
        velY = 0f
        lastGyroTimestampNs = 0L
        lastAccelTimestampNs = 0L
        stationaryFrames = 0
    }

    /**
     * Processes a gyroscope reading (rad/s).
     *  - yaw (z-axis) -> horizontal cursor movement (negated for natural air-mouse aim)
     *  - pitch (x-axis) -> vertical cursor movement
     */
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

        // Slow adaptive bias tracking when stationary (ZUPT)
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

        // Combine yaw (z) with slight roll/y for ergonomic wrist pointing
        val rawYaw = -(cgz + cgy * 0.35f)
        val rawPitch = -cgx

        val dpiScale = (dpi / 1200f) * BASE_GYRO_SENSITIVITY * dtSec
        var dx = rawYaw * dpiScale
        var dy = rawPitch * dpiScale

        if (accelerationEnabled) {
            val speed = hypot(dx, dy)
            val gain = (0.85f + sqrt(speed) * 0.32f).coerceIn(0.85f, 3.2f)
            dx *= gain
            dy *= gain
        }

        return if (abs(dx) > 0.02f || abs(dy) > 0.02f) dx to dy else null
    }

    /**
     * Fallback accelerometer-only surface tracking (for devices without a gyroscope)
     * using [Sensor.TYPE_LINEAR_ACCELERATION] with ZUPT damping.
     */
    fun processLinearAccelFallback(ax: Float, ay: Float, timestampNs: Long): Pair<Float, Float>? {
        val prev = lastAccelTimestampNs
        lastAccelTimestampNs = timestampNs
        if (prev == 0L || !active) return null
        val dtSec = ((timestampNs - prev) / 1_000_000_000f).coerceIn(0.001f, 0.05f)

        val fx = if (abs(ax) < ACCEL_DEADZONE_MS2) 0f else ax
        val fy = if (abs(ay) < ACCEL_DEADZONE_MS2) 0f else ay

        if (fx == 0f && fy == 0f) {
            velX *= 0.65f
            velY *= 0.65f
            if (abs(velX) < 0.01f) velX = 0f
            if (abs(velY) < 0.01f) velY = 0f
            return null
        }

        // High-pass damped velocity integration
        velX = velX * 0.88f + fx * dtSec * 12f
        velY = velY * 0.88f - fy * dtSec * 12f

        val scale = (dpi / 1200f) * BASE_ACCEL_SENSITIVITY
        val dx = velX * scale
        val dy = velY * scale
        return if (abs(dx) > 0.05f || abs(dy) > 0.05f) dx to dy else null
    }

    val calibrating: Boolean
        get() = isCalibrating

    companion object {
        private const val CALIBRATION_SAMPLE_COUNT = 28
        private const val GYRO_DEADZONE_RAD_S = 0.028f
        private const val ACCEL_DEADZONE_MS2 = 0.14f
        private const val BASE_GYRO_SENSITIVITY = 920f
        private const val BASE_ACCEL_SENSITIVITY = 14f
    }
}

/**
 * Android sensor host wrapping [AirMouseMotionProcessor] with automatic gyroscope
 * preference and accelerometer-only fallback.
 */
class AirMouseSensorEngine(
    context: Context,
    private val onDelta: (dx: Float, dy: Float) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val gyroSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val linearAccelSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

    val processor = AirMouseMotionProcessor()

    val hasGyroscope: Boolean = gyroSensor != null
    val hasAnyMotionSensor: Boolean = gyroSensor != null || linearAccelSensor != null

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _isCalibrating = MutableStateFlow(false)
    val isCalibrating: StateFlow<Boolean> = _isCalibrating.asStateFlow()

    private val _motionActive = MutableStateFlow(false)
    val motionActive: StateFlow<Boolean> = _motionActive.asStateFlow()

    fun start() {
        val manager = sensorManager ?: return
        if (_isRunning.value) return
        processor.requestRecalibrate()
        _isCalibrating.value = true

        val primary = gyroSensor ?: linearAccelSensor ?: return
        manager.registerListener(this, primary, SensorManager.SENSOR_DELAY_GAME)
        if (gyroSensor != null && linearAccelSensor != null) {
            manager.registerListener(this, linearAccelSensor, SensorManager.SENSOR_DELAY_GAME)
        }
        _isRunning.value = true
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
        processor.active = false
        processor.reset()
        _motionActive.value = false
        _isRunning.value = false
        _isCalibrating.value = false
    }

    fun setClutchEngaged(engaged: Boolean) {
        processor.active = engaged
        _motionActive.value = engaged
        if (!engaged) {
            processor.reset()
        }
    }

    fun recalibrate() {
        processor.requestRecalibrate()
        _isCalibrating.value = true
    }

    fun updateTuning(dpi: Int, acceleration: Boolean) {
        processor.dpi = dpi
        processor.accelerationEnabled = acceleration
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                val delta = processor.processGyro(
                    gx = event.values[0],
                    gy = event.values[1],
                    gz = event.values[2],
                    timestampNs = event.timestamp
                )
                if (_isCalibrating.value && !processor.calibrating) {
                    _isCalibrating.value = false
                }
                if (delta != null) {
                    onDelta(delta.first, delta.second)
                }
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (!hasGyroscope) {
                    if (_isCalibrating.value) {
                        _isCalibrating.value = false
                    }
                    val delta = processor.processLinearAccelFallback(
                        ax = event.values[0],
                        ay = event.values[1],
                        timestampNs = event.timestamp
                    )
                    if (delta != null) {
                        onDelta(delta.first, delta.second)
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
