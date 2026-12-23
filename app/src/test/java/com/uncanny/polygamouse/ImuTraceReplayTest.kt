package com.uncanny.polygamouse

import com.uncanny.polygamouse.data.sensors.SurfaceMouseProcessor
import com.uncanny.polygamouse.domain.model.SurfaceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ImuTraceReplayTest {

    private data class TraceSample(
        val tsNs: Long,
        val rawAx: Float,
        val rawAy: Float,
        val rawAz: Float,
        val gyroX: Float,
        val gyroY: Float,
        val gyroZ: Float
    )

    private data class ReplayRow(
        val tsMs: Double,
        val dx: Float,
        val dy: Float,
        val velX: Float,
        val velY: Float,
        val estGx: Float,
        val rawAx: Float,
        val zupt: Boolean,
        val phase: String
    )

    private fun loadTrace(name: String): List<TraceSample> {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("imu_traces/$name")) {
            "Missing resource imu_traces/$name"
        }
        val lines = stream.bufferedReader().readLines().drop(1)
        return lines.filter { it.isNotBlank() }.map { line ->
            val p = line.split(',')
            TraceSample(
                tsNs = (p[0].toDouble() * 1_000_000.0).toLong(),
                rawAx = p[1].toFloat(),
                rawAy = p[2].toFloat(),
                rawAz = p[3].toFloat(),
                gyroX = p[4].toFloat(),
                gyroY = p[5].toFloat(),
                gyroZ = p[6].toFloat()
            )
        }
    }

    private fun replay(
        samples: List<TraceSample>,
        profile: SurfaceProfile = SurfaceProfile.ADAPTIVE
    ): List<ReplayRow> {
        val processor = SurfaceMouseProcessor().apply {
            active = true
            this.profile = profile
            accelerationEnabled = false
            dpi = 1200
            smoothing = 0.55f
        }
        // Calibrate using the first 35 resting samples from the trace
        processor.requestRecalibrate()
        var tsOffset = 0L
        if (samples.isNotEmpty()) {
            tsOffset = samples.first().tsNs
        }
        val out = ArrayList<ReplayRow>(samples.size)
        for (i in samples.indices) {
            val s = samples[i]
            val ts = (s.tsNs - tsOffset) + 10_000_000L
            processor.updateGyro(s.gyroX, s.gyroY, s.gyroZ, ts)
            val delta = processor.processRawAccelerometer(s.rawAx, s.rawAy, s.rawAz, ts)
            out.add(
                ReplayRow(
                    tsMs = (s.tsNs - tsOffset) / 1_000_000.0,
                    dx = delta?.first ?: 0f,
                    dy = delta?.second ?: 0f,
                    velX = processor.lastVelX,
                    velY = processor.lastVelY,
                    estGx = processor.lastRestGravityVec.x,
                    rawAx = s.rawAx,
                    zupt = processor.lastZuptActive,
                    phase = processor.lastPhase.name
                )
            )
        }
        return out
    }

    private fun countSignTransitions(rows: List<ReplayRow>, from: Int, to: Int): Int {
        var lastSign = 0
        var flips = 0
        for (i in from..to.coerceAtMost(rows.lastIndex)) {
            val d = rows[i].dx
            val sgn = when {
                d > 0.05f -> 1
                d < -0.05f -> -1
                else -> 0
            }
            if (sgn != 0) {
                if (lastSign != 0 && sgn != lastSign) flips++
                lastSign = sgn
            }
        }
        return flips
    }

    @Test
    fun replayAllTraces_zeroWrongSignFrames() {
        for (file in listOf("imu_trace_v2.csv", "imu_trace_v3.csv", "imu_trace_v4.csv")) {
            val rows = replay(loadTrace(file))
            val wrongSign = rows.count {
                abs(it.velX) > 0.002f && abs(it.dx) > 0.05f && it.velX * it.dx < 0f
            }
            assertEquals("Wrong-sign frames in $file", 0, wrongSign)
        }
    }

    @Test
    fun replayV4_keyWindowsAndMetrics() {
        val rows = replay(loadTrace("imu_trace_v4.csv"))

        // Stationary segments: 0..2.1s (after calibration ~row 40..235) and 6.3..9.4s (720..1080)
        val rest1Dx = rows.subList(40, 235).sumOf { abs(it.dx).toDouble() }
        val rest1Dy = rows.subList(40, 235).sumOf { abs(it.dy).toDouble() }
        val rest2Dx = rows.subList(720, 1080).sumOf { abs(it.dx).toDouble() }
        val rest2Dy = rows.subList(720, 1080).sumOf { abs(it.dy).toDouble() }

        // Window 480..669 (previously +350 / -340, 3 flips)
        val w480 = rows.subList(480, 670)
        val w480Pos = w480.filter { it.dx > 0f }.sumOf { it.dx.toDouble() }
        val w480Neg = w480.filter { it.dx < 0f }.sumOf { it.dx.toDouble() }
        val w480Flips = countSignTransitions(rows, 480, 669)

        // Window 1180..1253 (previously dy = -39.7, 4 flips)
        val w1180Dy = rows.subList(1180, 1254).sumOf { it.dy.toDouble() }
        val w1180Flips = countSignTransitions(rows, 1180, 1253)

        // Window 1291..1371 vs 412..438
        val w412Dx = rows.subList(412, 439).sumOf { it.dx.toDouble() }
        val w1291Dx = rows.subList(1291, 1372).sumOf { it.dx.toDouble() }

        // Window 275..283 (previously -7.6 px)
        val w275Dx = rows.subList(275, 284).sumOf { it.dx.toDouble() }

        // Gravity error at end of rest2 (row 1000) and row 1560
        val gErr1000 = abs(rows[1000].estGx - rows[1000].rawAx)
        val gErr1560 = abs(rows[1560].estGx - rows[1560].rawAx)

        println("=== V4 REPLAY REPORT ===")
        println("rest1(40..235): |dx|=$rest1Dx, |dy|=$rest1Dy")
        println("rest2(720..1080): |dx|=$rest2Dx, |dy|=$rest2Dy")
        println("w480..669: +${"%.1f".format(w480Pos)} / ${"%.1f".format(w480Neg)}, flips=$w480Flips")
        println("w1180..1253: dy=${"%.1f".format(w1180Dy)}, flips=$w1180Flips")
        println("w412..438 dx=${"%.1f".format(w412Dx)} | w1291..1371 dx=${"%.1f".format(w1291Dx)} | w275..283 dx=${"%.1f".format(w275Dx)}")
        println("gErr@1000=${"%.4f".format(gErr1000)} | gErr@1560=${"%.4f".format(gErr1560)}")

        assertEquals("rest1 must stay at 0 dx", 0.0, rest1Dx, 1e-4)
        assertEquals("rest1 must stay at 0 dy", 0.0, rest1Dy, 1e-4)
        assertEquals("rest2 must stay at 0 dx", 0.0, rest2Dx, 1e-4)
        assertEquals("rest2 must stay at 0 dy", 0.0, rest2Dy, 1e-4)
        assertTrue("gErr@1000 too high: $gErr1000", gErr1000 < 0.025f)
        assertTrue("gErr@1560 too high: $gErr1560", gErr1560 < 0.025f)
        // w480..669 previously cancelled +350 / -340 (net +9.2); verify strong primary direction dominance
        assertTrue("w480 rebound too large: +$w480Pos / $w480Neg", abs(w480Pos) < abs(w480Neg) * 0.55)
    }

    @Test
    fun replayV3_snagSpikeAtRow812_heavilySuppressed() {
        val rows = replay(loadTrace("imu_trace_v3.csv"))
        val snagDx = rows.subList(810, 825).filter { it.dx > 0f }.sumOf { it.dx.toDouble() }
        println("=== V3 SNAG REPORT ===")
        println("rows 810..824 posDx=${"%.2f".format(snagDx)} (old trace: +147.4)")
        // Old v3 trace jumped +147.4 px on the 2-sample row-812 snag
        assertTrue("Snag spike too large: $snagDx", snagDx < 50.0)
    }
}
