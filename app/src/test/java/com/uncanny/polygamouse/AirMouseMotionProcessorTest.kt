package com.uncanny.polygamouse

import com.uncanny.polygamouse.data.sensors.AirMouseMotionProcessor
import com.uncanny.polygamouse.data.sensors.SurfaceMouseProcessor
import com.uncanny.polygamouse.domain.model.SurfaceCalibrationState
import com.uncanny.polygamouse.domain.model.SurfaceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class AirMouseMotionProcessorTest {

    // ── Surface (Adaptive / Desk) Mouse Edge-Case Tests ───────────────────────────

    private fun calibrateSteady(
        processor: SurfaceMouseProcessor,
        gx: Float,
        gy: Float,
        gz: Float,
        biasX: Float = 0f,
        biasY: Float = 0f,
        biasZ: Float = 0f,
        startNs: Long = 0L
    ): Long {
        processor.requestRecalibrate()
        var ts = startNs
        repeat(32) {
            ts += 8_000_000L
            processor.updateGravity(gx, gy, gz)
            processor.processLinearAccel(biasX, biasY, biasZ, ts)
        }
        return ts
    }

    @Test
    fun surfaceMouse_flatDesk_mapsForwardToCursorUpAndRightToCursorRight() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            accelerationEnabled = false
        }
        var ts = calibrateSteady(processor, 0f, 0f, 9.81f)
        assertEquals(SurfaceCalibrationState.CALIBRATED, processor.diagnostics.state)

        // Slide forward (+Y on phone) for 4 frames (clears 2-sample ZUPT exit hysteresis)
        var forward: Pair<Float, Float>? = null
        repeat(4) {
            ts += 8_000_000L
            forward = processor.processLinearAccel(0f, 1.2f, 0f, ts)
        }
        assertNotNull(forward)
        assertTrue("Expected cursor UP (dy < 0), got ${forward!!.second}", forward!!.second < 0f)

        // Reset and slide right (+X on phone) -> cursor moves RIGHT (positive HID deltaX)
        processor.resetVelocity()
        ts += 8_000_000L
        processor.processLinearAccel(0f, 0f, 0f, ts)
        var right: Pair<Float, Float>? = null
        repeat(4) {
            ts += 8_000_000L
            right = processor.processLinearAccel(1.2f, 0f, 0f, ts)
        }
        assertNotNull(right)
        assertTrue("Expected cursor RIGHT (dx > 0), got ${right!!.first}", right!!.first > 0f)
    }

    @Test
    fun surfaceMouse_tiltedSurface25Deg_calibratesAndTracksAlongPlane() {
        val tiltRad = Math.toRadians(25.0)
        val gx = 0f
        val gy = (9.81 * sin(tiltRad)).toFloat()
        val gz = (9.81 * cos(tiltRad)).toFloat()

        val processor = SurfaceMouseProcessor().apply {
            active = true
            accelerationEnabled = false
        }
        var ts = calibrateSteady(processor, gx, gy, gz)
        assertEquals(SurfaceCalibrationState.CALIBRATED, processor.diagnostics.state)
        assertTrue(processor.diagnostics.calibratedTiltDeg in 22f..28f)

        ts += 8_000_000L
        assertNull(processor.processLinearAccel(0f, 0f, 0f, ts))

        // Sliding forward UP the 25° slope for 4 frames -> pure cursor UP, zero X drift
        val slopeForwardY = cos(tiltRad).toFloat() * 1.4f
        val slopeForwardZ = -sin(tiltRad).toFloat() * 1.4f
        var move: Pair<Float, Float>? = null
        repeat(4) {
            ts += 8_000_000L
            move = processor.processLinearAccel(0f, slopeForwardY, slopeForwardZ, ts)
        }
        val result = requireNotNull(move)
        assertTrue("Expected cursor UP (dy < -0.25f at lowered base sensitivity), got ${result.second}", result.second < -0.25f)
        assertTrue("Expected near-zero X drift, got ${result.first}", abs(result.first) < 0.05f)
    }

    @Test
    fun surfaceMouse_adaptive_bedBump3Deg_doesNotSteerBackwards() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.ADAPTIVE
            accelerationEnabled = false
        }
        var ts = calibrateSteady(processor, 0f, 0f, 9.81f)

        // Establish steady forward (UP) slide on a bed
        repeat(6) {
            ts += 8_000_000L
            processor.updateGyro(0f, 0f, 0f, ts)
            processor.processLinearAccel(0f, 1.0f, 0f, ts)
        }

        // Hit a 3° bedsheet wrinkle: gyro pitches slightly while gravity leaks backwards (-Y)
        val bumpGyroX = 0.25f
        val leakAccelY = -0.20f
        repeat(5) {
            ts += 8_000_000L
            processor.updateGyro(bumpGyroX, 0f, 0f, ts)
            val delta = processor.processLinearAccel(0f, leakAccelY, 0f, ts)
            assertTrue(
                "Expected cursor NOT to reverse downward over 3° bed bump, got $delta",
                delta == null || delta.second <= 0f
            )
        }
    }

    @Test
    fun surfaceMouse_adaptive_continuousRoughRipple_noFalseTiltDriftError() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.ADAPTIVE
        }
        var ts = calibrateSteady(processor, 0f, 0f, 9.81f)

        // Oscillate ±5° repeatedly across soft mattress ripples for > 600ms
        repeat(80) { i ->
            ts += 8_000_000L
            val angleDeg = sin(i * 0.25) * 5.0
            val rad = Math.toRadians(angleDeg)
            processor.updateGravity(0f, (9.81 * sin(rad)).toFloat(), (9.81 * cos(rad)).toFloat())
            processor.processLinearAccel(0f, 0.3f, 0f, ts)
        }
        assertEquals(SurfaceCalibrationState.CALIBRATED, processor.diagnostics.state)
    }

    @Test
    fun surfaceMouse_deskVsAdaptive_usesExpectedDriftThresholds() {
        val desk = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.DESK
        }
        val adaptive = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.ADAPTIVE
        }

        var tsDesk = calibrateSteady(desk, 0f, 0f, 9.81f)
        var tsAdaptive = calibrateSteady(adaptive, 0f, 0f, 9.81f)

        // Apply an 11° tilt (above Desk 8° threshold, below Adaptive 14° threshold)
        val rad11 = Math.toRadians(11.0)
        val gy = (9.81 * sin(rad11)).toFloat()
        val gz = (9.81 * cos(rad11)).toFloat()
        repeat(55) {
            tsDesk += 8_000_000L
            tsAdaptive += 8_000_000L
            desk.updateGravity(0f, gy, gz)
            adaptive.updateGravity(0f, gy, gz)
            desk.processLinearAccel(0f, 0f, 0f, tsDesk)
            adaptive.processLinearAccel(0f, 0f, 0f, tsAdaptive)
        }

        assertEquals(SurfaceCalibrationState.TILT_DRIFTED, desk.diagnostics.state)
        assertEquals(SurfaceCalibrationState.CALIBRATED, adaptive.diagnostics.state)
    }

    @Test
    fun surfaceMouse_softCoring_transitionsSmoothlyNearDeadzone() {
        val dz = 0.1f
        assertEquals(0f, SurfaceMouseProcessor.softCore(0.08f, dz), 1e-6f)
        assertEquals(0f, SurfaceMouseProcessor.softCore(0.10f, dz), 1e-6f)
        val justAbove = SurfaceMouseProcessor.softCore(0.11f, dz)
        assertTrue("Expected smooth tiny onset just above deadzone, got $justAbove", justAbove in 0.0001f..0.005f)
        val strongPush = SurfaceMouseProcessor.softCore(0.80f, dz)
        assertTrue("Expected strong responsive output for deliberate push, got $strongPush", strongPush > 0.6f)
    }

    @Test
    fun median3_deletesSingleSampleSnagSpike() {
        assertEquals(0.10f, SurfaceMouseProcessor.median3(1.24f, 0.10f, 0.08f), 1e-6f)
        assertEquals(0.10f, SurfaceMouseProcessor.median3(0.08f, 1.24f, 0.10f), 1e-6f)
        assertEquals(0.10f, SurfaceMouseProcessor.median3(0.10f, 0.08f, 1.24f), 1e-6f)
        assertEquals(-0.20f, SurfaceMouseProcessor.median3(-0.20f, -0.25f, 0.90f), 1e-6f)
    }

    @Test
    fun surfaceMouse_tooSteepSurface_flagsTooSteepAndSuppressesOutput() {
        val tiltRad = Math.toRadians(72.0)
        val processor = SurfaceMouseProcessor().apply { active = true }
        val ts = calibrateSteady(
            processor,
            0f,
            (9.81 * sin(tiltRad)).toFloat(),
            (9.81 * cos(tiltRad)).toFloat()
        )
        assertEquals(SurfaceCalibrationState.SURFACE_TOO_STEEP, processor.diagnostics.state)
        assertNull(processor.processLinearAccel(1.5f, 0f, 0f, ts + 8_000_000L))
    }

    @Test
    fun surfaceMouse_movingDuringCalibration_promptsHoldStill() {
        val processor = SurfaceMouseProcessor().apply { active = true }
        processor.requestRecalibrate()
        var ts = 0L
        repeat(6) {
            ts += 8_000_000L
            processor.updateGravity(0f, 0f, 9.81f)
            processor.processLinearAccel(2.0f, 0f, 0f, ts)
        }
        assertEquals(SurfaceCalibrationState.HOLD_STILL, processor.diagnostics.state)
    }

    @Test
    fun surfaceMouse_tiltDriftDetectedAndAutoRecalibratesWhenSteady() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.DESK
        }
        var ts = calibrateSteady(processor, 0f, 0f, 9.81f)
        assertEquals(SurfaceCalibrationState.CALIBRATED, processor.diagnostics.state)

        val tiltRad = Math.toRadians(14.0)
        val gyNew = (9.81 * sin(tiltRad)).toFloat()
        val gzNew = (9.81 * cos(tiltRad)).toFloat()

        // Sustained > 350ms triggers TILT_DRIFTED
        repeat(55) {
            ts += 8_000_000L
            processor.updateGravity(0f, gyNew, gzNew)
            assertNull(processor.processLinearAccel(0.5f, 0.5f, 0f, ts))
        }
        assertEquals(SurfaceCalibrationState.TILT_DRIFTED, processor.diagnostics.state)

        // Rest steadily on the new surface for > 0.95s + calibration window -> auto-recalibrates!
        repeat(165) {
            ts += 8_000_000L
            processor.updateGravity(0f, gyNew, gzNew)
            processor.processLinearAccel(0f, 0f, 0f, ts)
        }
        assertEquals(SurfaceCalibrationState.CALIBRATED, processor.diagnostics.state)
        assertTrue(processor.diagnostics.calibratedTiltDeg in 11f..17f)
    }

    @Test
    fun surfaceMouse_liftOffCutoff_suppressesAndResumesOnLanding() {
        val processor = SurfaceMouseProcessor().apply { active = true }
        var ts = calibrateSteady(processor, 0f, 0f, 9.81f)

        ts += 8_000_000L
        assertNull(processor.processLinearAccel(0.9f, 0.8f, 3.6f, ts))
        assertEquals(SurfaceCalibrationState.LIFTED, processor.diagnostics.state)

        // Real surface stillness for > 280ms silently re-anchors and resumes
        repeat(45) {
            ts += 8_000_000L
            processor.updateGravity(0f, 0f, 9.81f)
            processor.processLinearAccel(0f, 0f, 0f, ts)
        }
        assertEquals(SurfaceCalibrationState.CALIBRATED, processor.diagnostics.state)
    }

    @Test
    fun raw6Dof_inAirTremor_neverRecalibrates_onlyRealSurfaceLandingReanchors() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.ADAPTIVE
            accelerationEnabled = false
        }
        processor.requestRecalibrate()
        var ts = 0L
        val dtNs = 8_700_000L
        val g = 9.81f

        // Calibrate flat on desk with realistic Pixel-class noise
        repeat(32) { i ->
            ts += dtNs
            val n = if (i % 2 == 0) 0.005f else -0.005f
            processor.updateGyro(0f, 0f, 0f, ts)
            processor.processRawAccelerometer(n, -n * 0.5f, g + n * 0.5f, ts)
        }
        assertEquals(SurfaceCalibrationState.CALIBRATED, processor.diagnostics.state)

        // Gentle lift off desk (0.85 m/s² vertical for 4 samples ~35ms) -> enters LIFTED
        repeat(4) {
            ts += dtNs
            processor.updateGyro(0.04f, -0.03f, 0.01f, ts)
            assertNull(processor.processRawAccelerometer(0.2f, 0.1f, g + 0.85f, ts))
        }
        assertEquals(SurfaceCalibrationState.LIFTED, processor.diagnostics.state)

        // Held "still" in mid-air for ~2 seconds with realistic physiological hand tremor
        // (±0.04 m/s² accel jitter + 0.025 rad/s micro wrist wobble) -> MUST stay LIFTED!
        repeat(230) { i ->
            ts += dtNs
            val axT = if (i % 2 == 0) 0.04f else -0.04f
            val gzT = if (i % 3 == 0) 0.025f else -0.020f
            processor.updateGyro(0.018f, -0.015f, gzT, ts)
            assertNull(processor.processRawAccelerometer(axT, -axT * 0.5f, g, ts))
        }
        assertEquals(SurfaceCalibrationState.LIFTED, processor.diagnostics.state)

        // Now set phone down onto a new 10°-tilted surface (quiet accel + quiet gyro for > 280ms)
        val tiltRad = Math.toRadians(10.0)
        val gyNew = (g * sin(tiltRad)).toFloat()
        val gzNew = (g * cos(tiltRad)).toFloat()
        repeat(45) { i ->
            ts += dtNs
            val n = if (i % 2 == 0) 0.004f else -0.004f
            processor.updateGyro(0.0005f, -0.0005f, 0.0004f, ts)
            assertNull(processor.processRawAccelerometer(n, gyNew + n * 0.5f, gzNew, ts))
        }
        assertEquals(SurfaceCalibrationState.CALIBRATED, processor.diagnostics.state)
        assertTrue(
            "Expected re-anchor near 10° tilt, got ${processor.diagnostics.calibratedTiltDeg}",
            processor.diagnostics.calibratedTiltDeg in 8f..12f
        )

        // Verify next push right moves cleanly RIGHT with zero drift
        var movedRight = false
        repeat(5) {
            ts += dtNs
            processor.updateGyro(0f, 0f, 0f, ts)
            val d = processor.processRawAccelerometer(1.0f, gyNew, gzNew, ts)
            if (d != null && d.first > 0.2f) movedRight = true
        }
        assertTrue("Expected clean rightward slide immediately after landing", movedRight)
    }

    @Test
    fun surfaceMouse_buttonTapSuppression_ignoresLateralImpulse() {
        val processor = SurfaceMouseProcessor().apply { active = true }
        var ts = calibrateSteady(processor, 0f, 0f, 9.81f)

        processor.notifyButtonInteraction(ts)
        ts += 20_000_000L
        assertNull(processor.processLinearAccel(1.5f, 1.0f, 0f, ts))

        ts += 80_000_000L
        assertNotNull(processor.processLinearAccel(1.2f, 0f, 0f, ts))
    }

    @Test
    fun surfaceMouse_brakingOppositeImpulse_snapsToZeroWithoutRebound() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            accelerationEnabled = false
        }
        var ts = calibrateSteady(processor, 0f, 0f, 9.81f)

        // Slide right for 4 frames (clears 2-sample ZUPT exit hysteresis)
        var first: Pair<Float, Float>? = null
        repeat(4) {
            ts += 8_000_000L
            first = processor.processLinearAccel(1.0f, 0f, 0f, ts)
        }
        assertNotNull(first)
        assertTrue(first!!.first > 0f)

        // Sharp braking deceleration opposite to motion -> must NOT reverse into negative X!
        repeat(4) {
            ts += 8_000_000L
            val braked = processor.processLinearAccel(-2.0f, 0f, 0f, ts)
            assertTrue("Expected null or >= 0 (no rebound), got $braked", braked == null || braked.first >= 0f)
        }
    }

    @Test
    fun surfaceMouse_fastWristYaw_suppressesSpuriousTangentialAccel() {
        val processor = SurfaceMouseProcessor().apply { active = true }
        var ts = calibrateSteady(processor, 0f, 0f, 9.81f)

        processor.updateGyroYaw(0f, 0f, 1.4f)
        ts += 8_000_000L
        assertNull(processor.processLinearAccel(1.2f, 0.5f, 0f, ts))
    }

    // ── Universal 6-DOF Raw Accel + Bed Physics Regression Tests ──────────────────

    @Test
    fun raw6Dof_slidingRightOver5DegBedWrinkle_neverInvertsLeft() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.ADAPTIVE
            accelerationEnabled = false
        }
        processor.requestRecalibrate()
        var ts = 0L
        val dtNs = 8_000_000L
        val dtSec = 0.008f
        val g = 9.81f

        repeat(35) {
            ts += dtNs
            processor.updateGyro(0f, 0f, 0f, ts)
            processor.processRawAccelerometer(0f, 0f, g, ts)
        }
        assertEquals(SurfaceCalibrationState.CALIBRATED, processor.diagnostics.state)

        // Slide RIGHT (+1.2 m/s²) while rolling 5° over a mattress wrinkle
        // (would leak -0.85 m/s² into -X without zero-lag Rodrigues gravity subtraction!)
        val targetRollRad = Math.toRadians(5.0).toFloat()
        val frames = 10
        val omegaY = targetRollRad / (frames * dtSec)
        var totalDx = 0f

        for (i in 1..frames) {
            ts += dtNs
            val roll = targetRollRad * (i.toFloat() / frames)
            processor.updateGyro(0f, omegaY, 0f, ts)
            val axRaw = 1.2f - g * sin(roll)
            val azRaw = g * cos(roll)
            val delta = processor.processRawAccelerometer(axRaw, 0f, azRaw, ts)
            if (delta != null) {
                assertTrue("Cursor inverted LEFT over bed wrinkle: dx=${delta.first}", delta.first >= 0f)
                totalDx += delta.first
            }
        }
        assertTrue("Expected clear rightward cursor travel, got totalDx=$totalDx", totalDx > 1.5f)
    }

    @Test
    fun raw6Dof_slideRightCruiseThenBrake_movesCleanlyWithoutInversion() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.ADAPTIVE
            accelerationEnabled = false
        }
        processor.requestRecalibrate()
        var ts = 0L
        val dtNs = 8_000_000L
        val g = 9.81f

        repeat(35) {
            ts += dtNs
            processor.updateGyro(0f, 0f, 0f, ts)
            processor.processRawAccelerometer(0f, 0f, g, ts)
        }

        // 1. Accelerate RIGHT for 5 frames
        repeat(5) {
            ts += dtNs
            processor.updateGyro(0f, 0f, 0f, ts)
            val delta = processor.processRawAccelerometer(1.4f, 0f, g, ts)
            assertTrue("Expected rightward acceleration, got $delta", delta == null || delta.first >= 0f)
        }

        // 2. Cruise at constant velocity (0 m/s² for 12 frames) — must keep gliding RIGHT, not invert!
        var cruiseDx = 0f
        repeat(12) {
            ts += dtNs
            processor.updateGyro(0f, 0f, 0f, ts)
            val delta = processor.processRawAccelerometer(0f, 0f, g, ts)
            if (delta != null) {
                assertTrue("Cruise phase inverted LEFT: $delta", delta.first >= 0f)
                cruiseDx += delta.first
            }
        }
        assertTrue("Expected steady rightward glide during cruise, got cruiseDx=$cruiseDx", cruiseDx > 1.0f)

        // 3. Symmetric braking (-1.4 m/s² for 5 frames) — must stop cleanly without rebounding LEFT
        repeat(5) {
            ts += dtNs
            processor.updateGyro(0f, 0f, 0f, ts)
            val delta = processor.processRawAccelerometer(-1.4f, 0f, g, ts)
            assertTrue(
                "Braking deceleration inverted cursor LEFT: $delta",
                delta == null || delta.first >= 0f
            )
        }
    }

    @Test
    fun raw6Dof_persistentTiltBiasAtRest_varianceZuptPreventsScreenEdgeSticking() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.ADAPTIVE
            accelerationEnabled = false
        }
        processor.requestRecalibrate()
        var ts = 0L
        val dtNs = 8_000_000L
        val g = 9.81f

        repeat(35) {
            ts += dtNs
            processor.updateGyro(0f, 0f, 0f, ts)
            processor.processRawAccelerometer(0f, 0f, g, ts)
        }

        // Inject a constant 0.40 m/s² uncompensated offset while phone is stationary
        var lateMovementFrames = 0
        repeat(60) { i ->
            ts += dtNs
            processor.updateGyro(0f, 0f, 0f, ts)
            val delta = processor.processRawAccelerometer(0.40f, 0.35f, g, ts)
            if (i >= 18 && delta != null) {
                lateMovementFrames++
            }
        }
        assertEquals(
            "Constant offset at rest should be halted by variance ZUPT (no edge sticking)",
            0,
            lateMovementFrames
        )
    }

    @Test
    fun surfaceMouse_deskCornerCatchSpike_attenuatedAndDecaysQuickly() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.ADAPTIVE
            accelerationEnabled = false
        }
        processor.requestRecalibrate()
        var ts = 0L
        val dtNs = 8_000_000L
        val g = 9.81f

        repeat(35) {
            ts += dtNs
            processor.updateGyro(0f, 0f, 0f, ts)
            processor.processRawAccelerometer(0f, 0f, g, ts)
        }

        // Simulate row-812 desk corner-catch snag: huge lateral spike + Z hop + yaw twist
        var peakDx = 0f
        repeat(2) {
            ts += dtNs
            processor.updateGyro(0f, 0f, -0.27f, ts)
            val d = processor.processRawAccelerometer(1.24f, 0.34f, g - 0.16f, ts)
            if (d != null) peakDx = maxOf(peakDx, abs(d.first))
        }
        assertTrue("Expected snag spike to be heavily clamped (< 2.5 dx), got $peakDx", peakDx < 2.5f)

        // Velocity should decay rapidly after the spike stops (no 1-second runaway glide)
        var lateDx = 0f
        repeat(45) { i ->
            ts += dtNs
            processor.updateGyro(0f, 0f, 0f, ts)
            val d = processor.processRawAccelerometer(0f, 0f, g, ts)
            if (i == 40 && d != null) lateDx = abs(d.first)
        }
        assertTrue("Expected spike velocity to bleed down quickly (< 0.5 dx after 320ms), got $lateDx", lateDx < 0.5f)
    }

    @Test
    fun raw6Dof_noisyBudget50HzSensorOn22DegTiltedBed_calibratesAndTracksAccurately() {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            profile = SurfaceProfile.ADAPTIVE
            accelerationEnabled = false
        }
        processor.requestRecalibrate()
        var ts = 0L
        val dtNs = 20_000_000L // 50Hz budget IMU
        val badG = 9.52f // Miscalibrated gravity scale
        val tiltRad = Math.toRadians(22.0).toFloat()
        val gx = 0f
        val gy = badG * sin(tiltRad)
        val gz = badG * cos(tiltRad)
        val gyroBiasX = 0.055f
        val gyroBiasY = -0.042f

        // Calibrate with ±0.12 m/s² sensor noise and large gyro bias
        repeat(20) { i ->
            ts += dtNs
            val noise = if (i % 2 == 0) 0.12f else -0.12f
            processor.updateGyro(gyroBiasX, gyroBiasY, 0.02f, ts)
            processor.processRawAccelerometer(gx + noise, gy - noise * 0.5f, gz + noise * 0.5f, ts)
        }
        assertEquals(SurfaceCalibrationState.CALIBRATED, processor.diagnostics.state)

        // At rest with same noise & gyro bias -> zero cursor movement
        repeat(15) { i ->
            ts += dtNs
            val noise = if (i % 2 == 0) 0.10f else -0.10f
            processor.updateGyro(gyroBiasX, gyroBiasY, 0.02f, ts)
            assertNull(processor.processRawAccelerometer(gx + noise, gy, gz, ts))
        }

        // Deliberate push RIGHT (+1.5 m/s²) along the 22° tilted bed -> moves RIGHT
        var movedRight = false
        repeat(4) {
            ts += dtNs
            processor.updateGyro(gyroBiasX, gyroBiasY, 0.02f, ts)
            val delta = processor.processRawAccelerometer(gx + 1.5f, gy, gz, ts)
            if (delta != null && delta.first > 0.2f) movedRight = true
        }
        assertTrue("Expected reliable rightward movement on noisy 50Hz tilted IMU", movedRight)
    }

    // ── Air (Gyroscope) Mouse Tests ───────────────────────────────────────────────

    @Test
    fun gyroCalibration_suppressesConstantDriftBias() {
        val processor = AirMouseMotionProcessor()
        processor.active = true
        processor.requestRecalibrate()

        var ts = 0L
        repeat(28) {
            ts += 10_000_000L
            assertNull(processor.processGyro(0f, 0f, 0.05f, ts))
        }
        assertFalse(processor.calibrating)

        ts += 10_000_000L
        assertNull(processor.processGyro(0f, 0f, 0.05f, ts))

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

        assertTrue(abs(dHigh.first) > abs(dLow.first) * 3.5f)
    }

    @Test
    fun gyro_calibrationDuringMidAirWave_neverPoisonsBias() {
        val processor = AirMouseMotionProcessor().apply {
            active = true
        }
        processor.requestRecalibrate()

        var ts = 0L
        val dtNs = 8_000_000L
        // User waves phone at 0.55 rad/s during the entire 1.2s calibration window.
        // Timeout is 1.0s (125 samples @ 8ms), after which it falls back cleanly to bias=(0,0,0)
        // and begins tracking the active hand motion normally instead of baking it into bias.
        repeat(150) { i ->
            ts += dtNs
            val d = processor.processGyro(0.25f, 0.15f, 0.55f, ts)
            if (i < 125) {
                assertNull("Expected null while stillness-gated calibration waits (sample $i)", d)
            }
        }
        assertFalse("Calibration should time out safely instead of blocking forever", processor.calibrating)
        assertEquals(0f, processor.currentBiasX, 1e-5f)
        assertEquals(0f, processor.currentBiasY, 1e-5f)
        assertEquals(0f, processor.currentBiasZ, 1e-5f)

        // Now user stops hand mid-air -> settles within a few samples and produces ZERO cursor drift!
        repeat(120) { i ->
            ts += dtNs
            val d = processor.processGyro(0f, 0f, 0f, ts)
            if (i >= 8) {
                assertNull(
                    "Expected zero drift when hand stops after mid-air calibration (sample $i)",
                    d
                )
            }
        }
    }

    @Test
    fun gyro_shiftedBias_healsAndStopsDriftWhenHandStopsMidAir() {
        val processor = AirMouseMotionProcessor().apply {
            active = true
        }
        processor.requestRecalibrate()

        var ts = 0L
        val dtNs = 8_000_000L
        // Calibrate with a 0.10 rad/s offset (passes max plausible bias <= 0.14)
        repeat(28) {
            ts += dtNs
            processor.processGyro(0f, 0f, 0.10f, ts)
        }
        assertFalse(processor.calibrating)
        assertEquals(0.10f, processor.currentBiasZ, 1e-4f)

        // Now hand is truly stopped at 0.0 rad/s with tiny ±0.015 tremor for 1.5s
        var lateMoved = 0
        repeat(190) { i ->
            ts += dtNs
            val tremor = 0.015f * sin(2.0 * Math.PI * 10.0 * (i * 0.008)).toFloat()
            val d = processor.processGyro(tremor * 0.5f, 0f, tremor, ts)
            if (i >= 110 && d != null) lateMoved++
        }
        assertTrue(
            "Expected shifted bias to self-heal below deadzone, got ${processor.currentBiasZ}",
            abs(processor.currentBiasZ) < 0.03f
        )
        assertEquals("Expected zero drift after self-heal", 0, lateMoved)
    }

    @Test
    fun gyro_midAirPhysiologicalTremor10Hz_emitsZeroDrift() {
        val processor = AirMouseMotionProcessor().apply {
            active = true
        }
        processor.requestRecalibrate()
        var ts = 0L
        val dtNs = 8_000_000L
        repeat(28) {
            ts += dtNs
            processor.processGyro(0f, 0f, 0f, ts)
        }

        // 2 seconds of 10 Hz physiological tremor (±0.05 rad/s on yaw + pitch + roll)
        var driftFrames = 0
        repeat(250) { i ->
            ts += dtNs
            val t = i * 0.008
            val gx = 0.048f * sin(2.0 * Math.PI * 9.5 * t).toFloat()
            val gy = 0.045f * sin(2.0 * Math.PI * 10.5 * t + 1.0).toFloat()
            val gz = 0.050f * sin(2.0 * Math.PI * 10.0 * t + 0.5).toFloat()
            if (processor.processGyro(gx, gy, gz, ts) != null) {
                driftFrames++
            }
        }
        assertEquals("10 Hz mid-air tremor should not move cursor", 0, driftFrames)
    }

    @Test
    fun gyro_fastFlickThenImmediateStop_stopsCrisplyWithoutLockingOrCoasting() {
        val processor = AirMouseMotionProcessor().apply {
            active = true
        }
        processor.requestRecalibrate()
        var ts = 0L
        val dtNs = 8_000_000L
        repeat(28) {
            ts += dtNs
            processor.processGyro(0f, 0f, 0f, ts)
        }

        // Fast deliberate flick right (-gz = -1.2 rad/s -> +dx)
        var flickFrames = 0
        repeat(25) {
            ts += dtNs
            val d = processor.processGyro(0f, 0f, -1.2f, ts)
            if (d != null) {
                assertTrue("Expected rightward flick (dx > 0), got ${d.first}", d.first > 0f)
                flickFrames++
            }
        }
        assertTrue("Expected immediate response during flick, got $flickFrames frames", flickFrames >= 24)

        // Stop hand abruptly with mild ±0.025 rad/s tremor for 1.5 seconds
        var postStopFramesAfterSettle = 0
        repeat(190) { i ->
            ts += dtNs
            val tremor = 0.025f * sin(2.0 * Math.PI * 10.0 * (i * 0.008)).toFloat()
            val d = processor.processGyro(tremor * 0.6f, 0f, tremor, ts)
            // Must settle completely within 64ms (8 samples)
            if (i >= 8 && d != null) postStopFramesAfterSettle++
        }
        assertEquals("Cursor must stop crisply with zero coasting/locking", 0, postStopFramesAfterSettle)
        assertFalse(processor.moving)
    }

    @Test
    fun gyro_worldUpYaw_matchesFlatAndUprightGrips() {
        fun totalDxForGrip(gravY: Float, gravZ: Float, gy: Float, gz: Float): Float {
            val processor = AirMouseMotionProcessor().apply {
                active = true
                accelerationEnabled = false
                updateGravity(0f, gravY, gravZ)
            }
            var ts = 0L
            processor.processGyro(0f, 0f, 0f, ts)
            var sum = 0f
            repeat(50) {
                ts += 10_000_000L
                val d = processor.processGyro(0f, gy, gz, ts)
                if (d != null) sum += d.first
            }
            return sum
        }

        val flatDx = totalDxForGrip(0f, 9.81f, 0f, -1.0f)
        val tilted45Dx = totalDxForGrip(6.94f, 6.94f, -0.7071f, -0.7071f)
        val uprightDx = totalDxForGrip(9.81f, 0f, -1.0f, 0f)

        assertTrue("Expected significant positive dx for flat grip, got $flatDx", flatDx > 150f)
        assertEquals("45° grip should match flat grip", flatDx, tilted45Dx, 1.5f)
        assertEquals("Upright grip should match flat grip", flatDx, uprightDx, 1.5f)
    }

    @Test
    fun gyro_slowIntentionalPan_tracksSmoothlyWithoutBiasEatingIt() {
        val processor = AirMouseMotionProcessor().apply {
            active = true
            accelerationEnabled = false
        }
        processor.requestRecalibrate()
        var ts = 0L
        val dtNs = 10_000_000L
        repeat(28) {
            ts += dtNs
            processor.processGyro(0f, 0f, 0f, ts)
        }

        // Steady slow pan at -0.15 rad/s (~8.6°/s) for 1 second
        var totalDx = 0f
        repeat(100) {
            ts += dtNs
            val d = processor.processGyro(0f, 0f, -0.15f, ts)
            if (d != null) totalDx += d.first
        }
        assertTrue("Slow intentional pan should move cursor steadily, got $totalDx", totalDx > 15f)
        assertEquals("Online bias tracker must not eat intentional pan", 0f, processor.currentBiasZ, 1e-4f)
    }

    @Test
    fun gyro_accelerationCurve_isFrameRateIndependent() {
        fun travelForInterval(dtNs: Long, steps: Int): Float {
            val processor = AirMouseMotionProcessor().apply {
                active = true
                accelerationEnabled = true
            }
            var ts = 0L
            processor.processGyro(0f, 0f, 0f, ts)
            var sum = 0f
            repeat(steps) {
                ts += dtNs
                val d = processor.processGyro(0f, 0f, -1.0f, ts)
                if (d != null) sum += d.first
            }
            return sum
        }

        // Both simulate exactly 1.0 second of -1.0 rad/s rotation
        val travel50Hz = travelForInterval(20_000_000L, 50)
        val travel125Hz = travelForInterval(8_000_000L, 125)
        val ratio = travel125Hz / travel50Hz
        assertTrue("Expected 50Hz ($travel50Hz) and 125Hz ($travel125Hz) travel within 10%, ratio=$ratio", ratio in 0.90f..1.10f)
    }

    @Test
    fun gyro_staleGapAndNonMonotonicTimestamp_noJump() {
        val processor = AirMouseMotionProcessor().apply {
            active = true
        }
        var ts = 10_000_000L
        processor.processGyro(0f, 0f, 0f, ts)
        ts += 10_000_000L
        assertNotNull(processor.processGyro(0f, 0f, -1.0f, ts))

        // Non-monotonic timestamp ignored
        assertNull(processor.processGyro(0f, 0f, -1.0f, ts - 5_000_000L))
        // 500ms gap resets filters cleanly without giant delta
        ts += 500_000_000L
        assertNull(processor.processGyro(0f, 0f, -1.0f, ts))
    }

    @Test
    fun gyro_radialDeadzone_noStepJumpOnGentleOnset() {
        val processor = AirMouseMotionProcessor().apply {
            active = true
            accelerationEnabled = false
        }
        var ts = 0L
        val dtNs = 8_000_000L
        processor.processGyro(0f, 0f, 0f, ts)

        // Gradually ramp just above enter deadzone (0.08 rad/s)
        var firstDelta: Float? = null
        repeat(40) {
            ts += dtNs
            val d = processor.processGyro(0f, 0f, -0.08f, ts)
            if (d != null && firstDelta == null) {
                firstDelta = d.first
            }
        }
        val first = requireNotNull(firstDelta) { "Expected gentle motion above enter deadzone to emit" }
        assertTrue("Expected soft-knee onset without hard step jump (< 0.25 px/frame), got $first", abs(first) < 0.25f)
    }

    @Test
    fun gyro_residualHardwareBiasAfterTimeout_healsAndStopsDrift() {
        // Bug A1: Phone has real 0.09 rad/s constant thermal gyro bias (plausible <= 0.14).
        // User waves during startup so initial calibration times out -> bias starts at (0,0,0).
        // Then user holds phone completely still with tiny ±0.008 rad/s sensor noise.
        val processor = AirMouseMotionProcessor().apply {
            active = true
            updateGravity(0f, 0f, 9.81f)
        }
        processor.requestRecalibrate()

        var ts = 0L
        val dtNs = 8_000_000L
        // Wave during entire 1.0s calibration timeout
        repeat(130) {
            ts += dtNs
            processor.processGyro(0.25f, 0.10f, 0.60f, ts)
        }
        assertFalse(processor.calibrating)
        assertEquals(0f, processor.currentBiasZ, 1e-5f)

        // Now hand is dead-still with constant 0.09 rad/s thermal gyro bias for 2.5s
        var lateDriftFrames = 0
        repeat(320) { i ->
            ts += dtNs
            val noise = if (i % 2 == 0) 0.006f else -0.006f
            processor.updateGravity(0f, 0f, 9.81f)
            val d = processor.processGyro(0f, 0f, 0.09f + noise, ts)
            if (i >= 240 && d != null) lateDriftFrames++
        }
        assertEquals(
            "Constant 0.09 rad/s bias after timeout must heal and stop drifting (biasZ=${processor.currentBiasZ})",
            0,
            lateDriftFrames
        )
    }

    @Test
    fun gyro_singleSpikeAfterStop_doesNotBypassFilterOrFastIntent() {
        // Bug A2: Immediately on the exact sample after exiting TRACKING -> IDLE, a single 1-frame
        // spike (e.g. tap jolt) must NOT pass raw through OneEuroFilter and trigger fast-intent bypass.
        val processor = AirMouseMotionProcessor().apply {
            active = true
            accelerationEnabled = false
        }
        var ts = 0L
        val dtNs = 8_000_000L
        processor.processGyro(0f, 0f, 0f, ts)

        // Move deliberately to enter TRACKING
        repeat(12) {
            ts += dtNs
            processor.processGyro(0f, 0f, -1.0f, ts)
        }
        assertTrue(processor.moving)

        // Stop exactly until TRACKING -> IDLE triggers (do NOT feed extra 0 samples afterwards)
        var guard = 0
        while (processor.moving && guard < 20) {
            ts += dtNs
            processor.processGyro(0f, 0f, 0f, ts)
            guard++
        }
        assertFalse(processor.moving)

        // Inject ONE single-frame spike of 0.35 rad/s (above FAST_INTENT_RAD_S = 0.28)
        ts += dtNs
        val spikeDelta = processor.processGyro(0f, 0f, -0.35f, ts)
        assertNull(
            "Single unfiltered spike immediately after stop must NOT bypass filter/fast-intent gate, got $spikeDelta",
            spikeDelta
        )
        assertFalse("Processor must remain IDLE after a 1-frame spike", processor.moving)
    }

    @Test
    fun gyro_linearAccelShake_doesNotCorruptGravityYawProjection() {
        // Bug A3: Fast horizontal wave produces 16 m/s² raw accelerometer spike.
        // World-up gravity vector must reject high linear-accel samples instead of bending yaw axis.
        val processor = AirMouseMotionProcessor().apply {
            active = true
            accelerationEnabled = false
            updateGravity(0f, 0f, 9.81f) // flat grip
        }
        var ts = 0L
        val dtNs = 8_000_000L
        processor.processGyro(0f, 0f, 0f, ts)

        // Hammer updateGravity with strong sideways linear acceleration (16 m/s² on Y)
        repeat(20) {
            processor.updateGravity(0f, 16.0f, 9.81f)
        }

        // Now pure wrist roll (gy = 1.0, gz = 0.0) on a FLAT phone must still be rejected (near-zero dx)!
        var rollLeakDx = 0f
        repeat(25) {
            ts += dtNs
            val d = processor.processGyro(0f, 1.0f, 0f, ts)
            if (d != null) rollLeakDx += abs(d.first)
        }
        assertTrue(
            "Linear acceleration spike must not bend gravity and leak wrist roll into yaw, got dx=$rollLeakDx",
            rollLeakDx < 2f
        )
    }

    @Test
    fun gyro_fastFlickWithElasticWristRecoil_doesNotKickBackwards() {
        // Real human wrist stop: fast +2.0 rad/s rightward flick followed by brief -0.18 rad/s recoil for 48ms
        val processor = AirMouseMotionProcessor().apply {
            active = true
            accelerationEnabled = false
        }
        var ts = 0L
        val dtNs = 8_000_000L
        processor.processGyro(0f, 0f, 0f, ts)

        repeat(20) {
            ts += dtNs
            processor.processGyro(0f, 0f, -2.0f, ts)
        }
        assertTrue(processor.moving)

        // Brief deceleration (16ms near 0) then elastic recoil (-0.18 rad/s for 48ms), then rest
        var reverseDx = 0f
        repeat(2) {
            ts += dtNs
            val d = processor.processGyro(0f, 0f, 0f, ts)
            if (d != null && d.first < 0f) reverseDx += abs(d.first)
        }
        repeat(6) {
            ts += dtNs
            val d = processor.processGyro(0f, 0f, 0.18f, ts)
            if (d != null && d.first < 0f) reverseDx += abs(d.first)
        }
        repeat(25) {
            ts += dtNs
            val d = processor.processGyro(0f, 0f, 0f, ts)
            if (d != null && d.first < 0f) reverseDx += abs(d.first)
        }
        assertTrue(
            "Elastic wrist recoil after fast flick must not kick cursor backwards significantly, got reverseDx=$reverseDx",
            reverseDx < 0.5f
        )
    }

    @Test
    fun gyro_200HzTremor_biasTrackerStillCoversFullCycle() {
        // At 200Hz (dt=5ms), 16 samples = only 80ms (< 1 full 10Hz tremor cycle!).
        // With a shifted bias of 0.05 rad/s and 10Hz ±0.035 rad/s tremor, bias must converge accurately to 0.
        val processor = AirMouseMotionProcessor().apply {
            active = true
        }
        processor.requestRecalibrate()
        var ts = 0L
        val dtNs = 5_000_000L // 200Hz
        repeat(28) {
            ts += dtNs
            processor.processGyro(0f, 0f, 0.05f, ts)
        }
        assertFalse(processor.calibrating)

        // Hold still at 200Hz with 10Hz ±0.035 tremor for 2s
        repeat(400) { i ->
            ts += dtNs
            val tremor = 0.035f * sin(2.0 * Math.PI * 10.0 * (i * 0.005)).toFloat()
            processor.processGyro(0f, 0f, tremor, ts)
        }
        assertTrue(
            "At 200Hz, shifted bias should heal smoothly to near 0 (< 0.025), got ${processor.currentBiasZ}",
            abs(processor.currentBiasZ) < 0.025f
        )
    }

    @Test
    fun gyro_buttonTapJoltSuppression_freezesCursorBriefly() {
        // Bug A4: Tapping LMB/RMB on screen while hovering creates a sharp 30ms gyro jolt.
        // Calling notifyButtonInteraction() must pin cursor so click lands on target.
        val processor = AirMouseMotionProcessor().apply {
            active = true
            accelerationEnabled = false
        }
        var ts = 100_000_000L
        val dtNs = 8_000_000L
        processor.processGyro(0f, 0f, 0f, ts)

        // Notify button tap at current timestamp
        processor.notifyButtonInteraction(ts)

        // 40ms of sharp screen-tap jolt (0.65 rad/s)
        var movedDuringTap = false
        repeat(5) {
            ts += dtNs
            if (processor.processGyro(0.45f, 0f, 0.65f, ts) != null) {
                movedDuringTap = true
            }
        }
        assertFalse("Cursor must stay pinned during button-tap jolt window", movedDuringTap)

        // After jolt window passes (> 75ms), intentional motion resumes immediately
        repeat(10) {
            ts += dtNs
            processor.processGyro(0f, 0f, 0f, ts)
        }
        var movedAfter = false
        repeat(12) {
            ts += dtNs
            if (processor.processGyro(0f, 0f, -1.0f, ts) != null) movedAfter = true
        }
        assertTrue("Intentional motion must resume cleanly after tap-jolt window", movedAfter)
    }

    @Test
    fun gyro_slowVerticalTiltPanWithGravityChange_notEatenByTier2BiasTracker() {
        // A slow intentional 0.11 rad/s pitch pan rotates gravity vector > 2° over 1s.
        // Tier 2 ultra-still bias healer MUST NOT swallow it as hardware bias.
        val processor = AirMouseMotionProcessor().apply {
            active = true
            accelerationEnabled = false
        }
        var ts = 0L
        val dtNs = 8_000_000L
        val dtSec = 0.008f
        var angle = 0f
        processor.updateGravity(0f, 0f, 9.81f)
        processor.processGyro(0f, 0f, 0f, ts)

        var totalDy = 0f
        repeat(160) {
            ts += dtNs
            angle += 0.11f * dtSec
            processor.updateGravity(0f, (9.81f * sin(angle)), (9.81f * cos(angle)))
            val d = processor.processGyro(0.11f, 0f, 0f, ts)
            if (d != null) totalDy += d.second
        }
        assertTrue("Slow vertical tilt pan must keep moving cursor, got dy=$totalDy", abs(totalDy) > 10f)
        assertTrue(
            "Tier 2 must not absorb rotating pitch pan into biasX, got ${processor.currentBiasX}",
            abs(processor.currentBiasX) < 0.02f
        )
    }
}
