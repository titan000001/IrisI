package dev.iris.stab

import android.content.Context
import android.util.Log
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Automatic IMU-to-camera exposure-midpoint timestamp offset calibrator.
 * Correlates downsampled luminance-centroid shifts against integrated gyro deltas
 * and persists the per-lens offset clamped to [-30 ms, +30 ms].
 */
class GyroSyncCalibrator(context: Context) {
    companion object {
        private const val TAG = "CAM_VERIFY"
        private const val PREFS = "iris_gyro_sync"
        private const val TARGET_FRAMES = 30
        private const val MAX_OFFSET_MS = 30
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile
    var calibrating = false
        private set

    @Volatile
    var activeOffsetMs: Int = 8
        private set

    @Volatile
    var lastStatus: String = "IDLE"
        private set

    private var activeLensKey = ""
    private var prevCx = -1f
    private var prevCy = -1f
    private val optDeltas = ArrayList<Float>(TARGET_FRAMES)
    private val timestamps = ArrayList<Long>(TARGET_FRAMES)
    private var onCompleteCb: ((Int) -> Unit)? = null

    fun loadOffsetMs(lensId: String): Int {
        activeLensKey = lensId
        activeOffsetMs = prefs.getInt("offset_ms_$lensId", 8).coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
        return activeOffsetMs
    }

    fun startCalibration(lensId: String, onComplete: (Int) -> Unit) {
        activeLensKey = lensId
        optDeltas.clear()
        timestamps.clear()
        prevCx = -1f
        prevCy = -1f
        onCompleteCb = onComplete
        calibrating = true
        lastStatus = "CAL..."
        Log.i(TAG, "GYRO_CAL_START | lens=$lensId")
    }

    fun onFrameCentroid(cx: Float, cy: Float, sensorTsNs: Long, gyro: GyroTracker) {
        if (!calibrating) return
        if (prevCx >= 0f && sensorTsNs > 0L) {
            optDeltas.add(cx - prevCx)
            timestamps.add(sensorTsNs)
            if (optDeltas.size >= TARGET_FRAMES) {
                calibrating = false
                val solved = solveBestOffsetMs(gyro)
                activeOffsetMs = solved
                prefs.edit().putInt("offset_ms_$activeLensKey", solved).apply()
                lastStatus = "${solved}ms"
                Log.i(TAG, "GYRO_CAL_DONE | lens=$activeLensKey offsetMs=$solved")
                onCompleteCb?.invoke(solved)
                onCompleteCb = null
            }
        }
        prevCx = cx; prevCy = cy
    }

    private fun solveBestOffsetMs(gyro: GyroTracker): Int {
        val omega = FloatArray(3)
        var bestMs = activeOffsetMs
        var bestScore = -1.0
        for (candMs in -MAX_OFFSET_MS..MAX_OFFSET_MS step 2) {
            val offNs = candMs * 1_000_000L
            var dot = 0.0; var normA = 0.0; var normB = 0.0
            for (i in 1 until optDeltas.size) {
                val t0 = timestamps[i - 1] + offNs
                val t1 = timestamps[i] + offNs
                if (!gyro.sampleMeanOmega(t0, t1, omega)) continue
                val a = optDeltas[i].toDouble()
                val b = omega[1].toDouble()
                dot += a * b; normA += a * a; normB += b * b
            }
            if (normA > 1e-8 && normB > 1e-8) {
                val corr = abs(dot / sqrt(normA * normB))
                if (corr > bestScore) {
                    bestScore = corr
                    bestMs = candMs
                }
            }
        }
        return bestMs.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
    }
}
