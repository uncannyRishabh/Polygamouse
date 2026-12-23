package com.uncanny.polygamouse.data.sensors

import android.content.Context
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Lightweight, low-latency CSV trace logger for diagnosing IMU motion on real devices.
 * Always writes to `getExternalFilesDir(null)/imu_trace.csv` so pulling is a single `adb pull`.
 */
class ImuTraceLogger(context: Context) {

    private val appContext = context.applicationContext
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ImuTraceWriter").apply { isDaemon = true }
    }

    @Volatile
    var isRecording: Boolean = false
        private set

    private var writer: BufferedWriter? = null
    private var startTimestampNs: Long = 0L

    fun outputFile(): File = File(appContext.getExternalFilesDir(null), FILE_NAME)

    fun start(): File {
        val file = outputFile()
        startTimestampNs = 0L
        ioExecutor.execute {
            runCatching {
                writer?.flush()
                writer?.close()
                file.parentFile?.mkdirs()
                val bw = BufferedWriter(FileWriter(file, false), 16 * 1024)
                bw.write(HEADER)
                bw.newLine()
                writer = bw
            }
        }
        isRecording = true
        return file
    }

    fun stop(): File {
        isRecording = false
        val file = outputFile()
        ioExecutor.execute {
            runCatching {
                writer?.flush()
                writer?.close()
                writer = null
            }
        }
        return file
    }

    fun logSample(
        timestampNs: Long,
        rawAx: Float,
        rawAy: Float,
        rawAz: Float,
        gyroX: Float,
        gyroY: Float,
        gyroZ: Float,
        linAx: Float,
        linAy: Float,
        linAz: Float,
        axSurf: Float,
        aySurf: Float,
        velX: Float,
        velY: Float,
        dx: Float,
        dy: Float,
        zupt: Boolean,
        state: String,
        estGx: Float = 0f,
        estGy: Float = 0f,
        estGz: Float = 0f,
        rawAccelVar: Float = 0f,
        gyroEnergy: Float = 0f,
        phase: String = "IDLE",
        corrGain: Float = 0f,
        skewUs: Long = 0L
    ) {
        if (!isRecording) return
        if (startTimestampNs == 0L) startTimestampNs = timestampNs
        val tsMs = (timestampNs - startTimestampNs) / 1_000_000.0
        val line = String.format(
            Locale.US,
            "%.2f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.3f,%.3f,%d,%s,%.4f,%.4f,%.4f,%.6f,%.6f,%s,%.4f,%d",
            tsMs,
            rawAx, rawAy, rawAz,
            gyroX, gyroY, gyroZ,
            linAx, linAy, linAz,
            axSurf, aySurf,
            velX, velY,
            dx, dy,
            if (zupt) 1 else 0,
            state,
            estGx, estGy, estGz,
            rawAccelVar, gyroEnergy,
            phase, corrGain, skewUs
        )
        ioExecutor.execute {
            runCatching {
                writer?.apply {
                    write(line)
                    newLine()
                }
            }
        }
    }

    companion object {
        const val FILE_NAME = "imu_trace.csv"
        private const val HEADER =
            "tsMs,rawAx,rawAy,rawAz,gyroX,gyroY,gyroZ,linAx,linAy,linAz,axSurf,aySurf,velX,velY,dx,dy,zupt,state,estGx,estGy,estGz,rawAccelVar,gyroEnergy,phase,corrGain,skewUs"
    }
}
