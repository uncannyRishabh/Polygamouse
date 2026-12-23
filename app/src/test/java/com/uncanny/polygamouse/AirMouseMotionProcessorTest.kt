package com.uncanny.polygamouse

import com.uncanny.polygamouse.data.sensors.AirMouseMotionProcessor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirMouseMotionProcessorTest {

    @Test
    fun gyroCalibration_suppressesConstantDriftBias() {
        val processor = AirMouseMotionProcessor()
        processor.active = true
        processor.requestRecalibrate()

        var ts = 0L
        // Simulate resting sensor with +0.05 rad/s bias on Z
        repeat(28) {
            ts += 10_000_000L
            assertNull(processor.processGyro(0f, 0f, 0.05f, ts))
        }
        assertFalse(processor.calibrating)

        // Same resting reading should now be suppressed by ZUPT + bias removal
        ts += 10_000_000L
        assertNull(processor.processGyro(0f, 0f, 0.05f, ts))

        // Deliberate yaw movement produces cursor delta
        ts += 10_000_000L
        val delta = processor.processGyro(0f, 0f, 0.85f, ts)
        assertNotNull(delta)
        assertTrue(delta!!.first < 0f)
    }

    @Test
    fun gyro_scalesWithDpi() {
        val lowDpi = AirMouseMotionProcessor().apply {
            active = true
            dpi = 600
            accelerationEnabled = false
        }
        val highDpi = AirMouseMotionProcessor().apply {
            active = true
            dpi = 2400
            accelerationEnabled = false
        }

        lowDpi.processGyro(0f, 0f, 0f, 10_000_000L)
        highDpi.processGyro(0f, 0f, 0f, 10_000_000L)

        val dLow = lowDpi.processGyro(0f, 0f, 1.0f, 20_000_000L)!!
        val dHigh = highDpi.processGyro(0f, 0f, 1.0f, 20_000_000L)!!

        assertTrue(kotlin.math.abs(dHigh.first) > kotlin.math.abs(dLow.first) * 3.5f)
    }
}
