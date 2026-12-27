package dev.iris.stab

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * High-rate IMU integrator on a dedicated HandlerThread (SENSOR_DELAY_FASTEST).
 * Uses TYPE_GYROSCOPE_UNCALIBRATED with fallback to TYPE_GYROSCOPE, plus accelerometer gravity
 * tracking for Horizon Lock. Stores integrated quaternions in a lock-free ring buffer.
 */
class GyroTracker(context: Context) : SensorEventListener {
    companion object {
        private const val TAG = "CAM_VERIFY"
        private const val RING_SIZE = 1024
        private const val MASK = RING_SIZE - 1
    }

    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val gyroSensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val accelSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var running = false

    @Volatile
    var sensorOrientationDeg: Int = 90

    private val tsBuf = LongArray(RING_SIZE)
    private val qwBuf = FloatArray(RING_SIZE)
    private val qxBuf = FloatArray(RING_SIZE)
    private val qyBuf = FloatArray(RING_SIZE)
    private val qzBuf = FloatArray(RING_SIZE)
    private val speedBuf = FloatArray(RING_SIZE)
    private val wxBuf = FloatArray(RING_SIZE)
    private val wyBuf = FloatArray(RING_SIZE)
    private val wzBuf = FloatArray(RING_SIZE)

    @Volatile
    private var writeSeq = 0L
    private var lastGyroTsNs = 0L
    private var curQ = Quat.IDENTITY
    private val mapped = FloatArray(3)

    @Volatile
    private var gravX = 0f

    @Volatile
    private var gravY = 9.81f

    @Volatile
    private var gravZ = 0f

    private var rateWindowStartNs = 0L
    private var rateWindowCount = 0

    @Volatile
    var measuredGyroHz: Int = 0
        private set

    val gyroSensorName: String get() = gyroSensor?.name ?: "NONE"
    val usingUncalibrated: Boolean get() = gyroSensor?.type == Sensor.TYPE_GYROSCOPE_UNCALIBRATED
    val latestTimestampNs: Long
        get() {
            val seq = writeSeq
            return if (seq > 0L) tsBuf[((seq - 1L) and MASK.toLong()).toInt()] else 0L
        }

    fun start(sensorOrientationDeg: Int = 90) {
        this.sensorOrientationDeg = sensorOrientationDeg
        if (running || gyroSensor == null) return
        val t = HandlerThread("Iris-IMU", Process.THREAD_PRIORITY_MORE_FAVORABLE).apply { start() }
        val h = Handler(t.looper)
        thread = t
        handler = h
        running = true
        lastGyroTsNs = 0L
        curQ = Quat.IDENTITY
        writeSeq = 0L
        rateWindowStartNs = 0L
        rateWindowCount = 0
        sensorManager?.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_FASTEST, h)
        accelSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, h) }
        Log.i(TAG, "GYRO_START | sensor=${gyroSensor.name} uncal=$usingUncalibrated orient=$sensorOrientationDeg")
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { sensorManager?.unregisterListener(this) }
        thread?.quitSafely()
        thread = null
        handler = null
        measuredGyroHz = 0
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE_UNCALIBRATED, Sensor.TYPE_GYROSCOPE -> {
                val ts = event.timestamp
                val rawX = if (event.sensor.type == Sensor.TYPE_GYROSCOPE_UNCALIBRATED) event.values[0] - event.values[3] else event.values[0]
                val rawY = if (event.sensor.type == Sensor.TYPE_GYROSCOPE_UNCALIBRATED) event.values[1] - event.values[4] else event.values[1]
                val rawZ = if (event.sensor.type == Sensor.TYPE_GYROSCOPE_UNCALIBRATED) event.values[2] - event.values[5] else event.values[2]

                Quat.mapImuToSensor(rawX, rawY, rawZ, sensorOrientationDeg, mapped)
                val sx = mapped[0]; val sy = mapped[1]; val sz = mapped[2]

                if (lastGyroTsNs > 0L && ts > lastGyroTsNs) {
                    val dt = ((ts - lastGyroTsNs) * 1e-9).toFloat().coerceIn(0f, 0.05f)
                    val dq = Quat.fromOmegaDt(sx, sy, sz, dt)
                    curQ = (curQ * dq).normalized()
                }
                lastGyroTsNs = ts

                val seq = writeSeq
                val idx = (seq and MASK.toLong()).toInt()
                tsBuf[idx] = ts
                qwBuf[idx] = curQ.w
                qxBuf[idx] = curQ.x
                qyBuf[idx] = curQ.y
                qzBuf[idx] = curQ.z
                wxBuf[idx] = sx
                wyBuf[idx] = sy
                wzBuf[idx] = sz
                speedBuf[idx] = sqrt(sx * sx + sy * sy + sz * sz)
                writeSeq = seq + 1L

                if (rateWindowStartNs == 0L) rateWindowStartNs = ts
                rateWindowCount++
                val elapsed = ts - rateWindowStartNs
                if (elapsed >= 1_000_000_000L) {
                    measuredGyroHz = ((rateWindowCount * 1_000_000_000.0) / elapsed).toInt()
                    rateWindowStartNs = ts
                    rateWindowCount = 0
                }
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val a = 0.08f
                gravX += (event.values[0] - gravX) * a
                gravY += (event.values[1] - gravY) * a
                gravZ += (event.values[2] - gravZ) * a
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    fun sampleOrientation(timestampNs: Long): Quat {
        val seq = writeSeq
        if (seq == 0L) return Quat.IDENTITY
        val count = seq.coerceAtMost(RING_SIZE.toLong()).toInt()
        val oldestSeq = seq - count
        val newestIdx = ((seq - 1L) and MASK.toLong()).toInt()
        val oldestIdx = (oldestSeq and MASK.toLong()).toInt()

        if (timestampNs <= tsBuf[oldestIdx]) {
            return Quat(qwBuf[oldestIdx], qxBuf[oldestIdx], qyBuf[oldestIdx], qzBuf[oldestIdx])
        }
        if (timestampNs >= tsBuf[newestIdx]) {
            return Quat(qwBuf[newestIdx], qxBuf[newestIdx], qyBuf[newestIdx], qzBuf[newestIdx])
        }

        var lo = 0
        var hi = count - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            val mIdx = ((oldestSeq + mid) and MASK.toLong()).toInt()
            if (tsBuf[mIdx] <= timestampNs) lo = mid else hi = mid
        }
        val i0 = ((oldestSeq + lo) and MASK.toLong()).toInt()
        val i1 = ((oldestSeq + hi) and MASK.toLong()).toInt()
        val t0 = tsBuf[i0]
        val t1 = tsBuf[i1]
        val frac = if (t1 > t0) ((timestampNs - t0).toFloat() / (t1 - t0).toFloat()).coerceIn(0f, 1f) else 0f
        val q0 = Quat(qwBuf[i0], qxBuf[i0], qyBuf[i0], qzBuf[i0])
        val q1 = Quat(qwBuf[i1], qxBuf[i1], qyBuf[i1], qzBuf[i1])
        return q0.slerp(q1, frac)
    }

    fun sampleAngularSpeed(timestampNs: Long): Float {
        val seq = writeSeq
        if (seq == 0L) return 0f
        val count = seq.coerceAtMost(RING_SIZE.toLong()).toInt()
        val oldestSeq = seq - count
        var lo = 0
        var hi = count - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            val mIdx = ((oldestSeq + mid) and MASK.toLong()).toInt()
            if (tsBuf[mIdx] <= timestampNs) lo = mid else hi = mid
        }
        return speedBuf[((oldestSeq + lo) and MASK.toLong()).toInt()]
    }

    fun sampleMeanOmega(tStartNs: Long, tEndNs: Long, out: FloatArray): Boolean {
        val seq = writeSeq
        if (seq == 0L || tEndNs <= tStartNs) return false
        val count = seq.coerceAtMost(RING_SIZE.toLong()).toInt()
        val oldestSeq = seq - count
        var sx = 0f; var sy = 0f; var sz = 0f; var n = 0
        for (i in 0 until count) {
            val idx = ((oldestSeq + i) and MASK.toLong()).toInt()
            val t = tsBuf[idx]
            if (t in tStartNs..tEndNs) {
                sx += wxBuf[idx]; sy += wyBuf[idx]; sz += wzBuf[idx]; n++
            }
        }
        if (n == 0) return false
        out[0] = sx / n; out[1] = sy / n; out[2] = sz / n
        return true
    }

    fun sampleHorizonRollRad(): Float {
        val gx = gravX; val gy = gravY
        val planar = sqrt(gx * gx + gy * gy)
        if (planar < 2.5f) return 0f
        return atan2(gx.toDouble(), gy.toDouble()).toFloat()
    }
}
