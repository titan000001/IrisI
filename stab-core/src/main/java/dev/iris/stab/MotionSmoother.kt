package dev.iris.stab

import android.graphics.Rect
import android.util.Size
import kotlin.math.exp
import kotlin.math.max

enum class StabMode(
    val label: String,
    val tag: String,
    val cropFactor: Float,
    val lookAheadFrames: Int,
) {
    OFF("STAB OFF", "OFF", 1.00f, 0),
    STANDARD("STAB STD", "STD", 1.10f, 0),
    ACTION("STAB ACT", "ACT", 1.18f, 4),
    HORIZON("STAB HRZ", "HRZ", 1.22f, 4),
    ;

    fun next(): StabMode = entries[(ordinal + 1) % entries.size]
}

/**
 * Pan-aware quaternion smoother + 4-frame bidirectional Gaussian look-ahead +
 * Horizon Lock + soft-spring border clamp (zero black edges).
 */
class MotionSmoother(
    private val gyro: GyroTracker,
    private val intrinsics: IntrinsicsModel,
) {
    companion object {
        const val ROW_COUNT = 17
        private val TEST_UV = floatArrayOf(
            0f, 0f, 0.5f, 0f, 1f, 0f,
            0f, 0.5f, 1f, 0.5f,
            0f, 1f, 0.5f, 1f, 1f, 1f,
        )
        private const val SAFE_MIN = 0.004f
        private const val SAFE_MAX = 0.996f
    }

    private var smoothQ: Quat = Quat.IDENTITY
    private var smoothInitialized = false
    private var prevCenterQ: Quat = Quat.IDENTITY
    private var hasPrevFrame = false
    private var reanchorFramesLeft = 0

    private val intr4 = FloatArray(4)
    private val rotScratch = FloatArray(9)
    private val testMat = FloatArray(9)

    val rowHomographies = FloatArray(ROW_COUNT * 9)
    val prevToCurrH = FloatArray(9).also { it[0] = 1f; it[4] = 1f; it[8] = 1f }
    var lastSmoothQuat: Quat = Quat.IDENTITY
        private set

    fun onLensSwitch() {
        hasPrevFrame = false
        reanchorFramesLeft = 6
        prevToCurrH[0] = 1f; prevToCurrH[1] = 0f; prevToCurrH[2] = 0f
        prevToCurrH[3] = 0f; prevToCurrH[4] = 1f; prevToCurrH[5] = 0f
        prevToCurrH[6] = 0f; prevToCurrH[7] = 0f; prevToCurrH[8] = 1f
    }

    fun computeLookAheadResidual(
        mode: StabMode,
        sensorTimestampNs: Long,
        exposureTimeNs: Long,
        rollingShutterSkewNs: Long,
        gyroOffsetNs: Long,
        lensId: String,
        cropRegion: Rect?,
        zoomRatio: Float,
        frameSize: Size,
        realtimeSmoothQ: Quat,
        outRowH: FloatArray,
    ) {
        val skewNs = rollingShutterSkewNs.coerceIn(0L, 33_000_000L)
        val tMid = sensorTimestampNs + (exposureTimeNs / 2L) + gyroOffsetNs + (skewNs / 2L)
        var qLa = computeLookAheadGaussian(tMid, mode)
        if (mode == StabMode.HORIZON) {
            val rollRad = gyro.sampleHorizonRollRad().coerceIn(-0.61f, 0.61f)
            qLa = qLa * Quat.fromAxisAngle(0f, 0f, 1f, -rollRad)
        }
        intrinsics.computeNormalized(lensId, cropRegion, zoomRatio, frameSize, intr4)
        val fx = intr4[0]; val fy = intr4[1]; val cx = intr4[2]; val cy = intr4[3]
        val residual = (qLa * realtimeSmoothQ.conjugate()).normalized()
        val extraCrop = if (mode == StabMode.HORIZON) 1.12f else 1.09f
        val safeScale = findSafeScale(residual, fx, fy, cx, cy, extraCrop)
        val safeDelta = Quat.IDENTITY.slerp(residual, safeScale)
        safeDelta.toRotMat3(rotScratch)
        for (row in 0 until ROW_COUNT) {
            Mat3.buildUvHomography(rotScratch, fx, fy, cx, cy, extraCrop, outRowH, row * 9)
        }
    }

    fun reset() {
        smoothInitialized = false
        hasPrevFrame = false
        smoothQ = Quat.IDENTITY
        prevCenterQ = Quat.IDENTITY
        setIdentityAll()
    }

    private fun setIdentityAll() {
        for (r in 0 until ROW_COUNT) {
            val o = r * 9
            rowHomographies[o + 0] = 1f; rowHomographies[o + 1] = 0f; rowHomographies[o + 2] = 0f
            rowHomographies[o + 3] = 0f; rowHomographies[o + 4] = 1f; rowHomographies[o + 5] = 0f
            rowHomographies[o + 6] = 0f; rowHomographies[o + 7] = 0f; rowHomographies[o + 8] = 1f
        }
        prevToCurrH[0] = 1f; prevToCurrH[1] = 0f; prevToCurrH[2] = 0f
        prevToCurrH[3] = 0f; prevToCurrH[4] = 1f; prevToCurrH[5] = 0f
        prevToCurrH[6] = 0f; prevToCurrH[7] = 0f; prevToCurrH[8] = 1f
    }

    fun computeFrame(
        mode: StabMode,
        sensorTimestampNs: Long,
        exposureTimeNs: Long,
        rollingShutterSkewNs: Long,
        gyroOffsetNs: Long,
        lensId: String,
        cropRegion: Rect?,
        zoomRatio: Float,
        frameSize: Size,
        useLookAhead: Boolean,
        oisDeltaQuat: Quat = Quat.IDENTITY,
    ): Float {
        if (mode == StabMode.OFF) {
            setIdentityAll()
            return 1.0f
        }

        val skewNs = rollingShutterSkewNs.coerceIn(0L, 33_000_000L)
        val tStart = sensorTimestampNs + (exposureTimeNs / 2L) + gyroOffsetNs
        val tMid = tStart + (skewNs / 2L)
        val qMidRaw = gyro.sampleOrientation(tMid) * oisDeltaQuat

        val qTarget = if (useLookAhead && mode.lookAheadFrames > 0) {
            computeLookAheadGaussian(tMid, mode)
        } else {
            computePanAwareRealtime(tMid, qMidRaw, mode)
        }

        val qWithHorizon = if (mode == StabMode.HORIZON) {
            val rollRad = gyro.sampleHorizonRollRad().coerceIn(-0.61f, 0.61f)
            qTarget * Quat.fromAxisAngle(0f, 0f, 1f, -rollRad)
        } else {
            qTarget
        }

        intrinsics.computeNormalized(lensId, cropRegion, zoomRatio, frameSize, intr4)
        val fx = intr4[0]; val fy = intr4[1]; val cx = intr4[2]; val cy = intr4[3]
        val crop = if (useLookAhead && mode.lookAheadFrames > 0) 1.09f else mode.cropFactor

        val rawCorrMid = qWithHorizon * qMidRaw.conjugate()
        val safeScale = findSafeScale(rawCorrMid, fx, fy, cx, cy, crop)
        val safeMidCorr = Quat.IDENTITY.slerp(rawCorrMid, safeScale)
        val qFinalTarget = (safeMidCorr * qMidRaw).normalized()

        for (row in 0 until ROW_COUNT) {
            val frac = row.toFloat() / (ROW_COUNT - 1).toFloat()
            val tRow = tStart + (frac * skewNs).toLong()
            val qRowRaw = gyro.sampleOrientation(tRow) * oisDeltaQuat
            val rCorr = (qFinalTarget * qRowRaw.conjugate()).normalized()
            rCorr.toRotMat3(rotScratch)
            Mat3.buildUvHomography(rotScratch, fx, fy, cx, cy, crop, rowHomographies, row * 9)
        }

        if (hasPrevFrame) {
            val deltaQ = (prevCenterQ * qFinalTarget.conjugate()).normalized()
            deltaQ.toRotMat3(rotScratch)
            Mat3.buildUvHomography(rotScratch, fx, fy, cx, cy, 1.0f, prevToCurrH, 0)
        } else {
            prevToCurrH[0] = 1f; prevToCurrH[1] = 0f; prevToCurrH[2] = 0f
            prevToCurrH[3] = 0f; prevToCurrH[4] = 1f; prevToCurrH[5] = 0f
            prevToCurrH[6] = 0f; prevToCurrH[7] = 0f; prevToCurrH[8] = 1f
            hasPrevFrame = true
        }
        prevCenterQ = qFinalTarget
        lastSmoothQuat = qFinalTarget
        return crop
    }

    private fun computePanAwareRealtime(tMid: Long, qMidRaw: Quat, mode: StabMode): Quat {
        if (!smoothInitialized) {
            smoothQ = qMidRaw
            smoothInitialized = true
            return qMidRaw
        }
        val speed = gyro.sampleAngularSpeed(tMid)
        val panBlend = ((speed - 0.10f) / 0.55f).coerceIn(0f, 1f)
        val baseAlpha = if (mode == StabMode.STANDARD) 0.08f else 0.05f
        val maxAlpha = 0.45f
        val alpha = if (reanchorFramesLeft > 0) {
            reanchorFramesLeft--
            0.55f
        } else {
            baseAlpha + (maxAlpha - baseAlpha) * panBlend * panBlend
        }
        smoothQ = smoothQ.slerp(qMidRaw, alpha)
        return smoothQ
    }

    private fun computeLookAheadGaussian(tMid: Long, mode: StabMode): Quat {
        val halfSpanNs = 130_000_000L
        val sigma = if (mode == StabMode.ACTION) 0.52f else 0.60f
        var accW = 0f; var accX = 0f; var accY = 0f; var accZ = 0f
        var wSum = 0f
        val qCenter = gyro.sampleOrientation(tMid)

        for (i in -4..4) {
            val u = i / 4f
            val dt = (u * halfSpanNs).toLong()
            val w = exp(-(u * u) / (2f * sigma * sigma))
            var q = gyro.sampleOrientation(tMid + dt)
            if (q.dot(qCenter) < 0f) {
                q = Quat(-q.w, -q.x, -q.y, -q.z)
            }
            accW += q.w * w; accX += q.x * w; accY += q.y * w; accZ += q.z * w
            wSum += w
        }
        return if (wSum > 1e-5f) {
            Quat(accW / wSum, accX / wSum, accY / wSum, accZ / wSum).normalized()
        } else qCenter
    }

    private fun findSafeScale(corr: Quat, fx: Float, fy: Float, cx: Float, cy: Float, crop: Float): Float {
        if (isScaleSafe(corr, 1.0f, fx, fy, cx, cy, crop)) return 1.0f
        var lo = 0f
        var hi = 1f
        repeat(8) {
            val mid = (lo + hi) * 0.5f
            if (isScaleSafe(corr, mid, fx, fy, cx, cy, crop)) lo = mid else hi = mid
        }
        return max(0f, lo * 0.96f)
    }

    private fun isScaleSafe(corr: Quat, scale: Float, fx: Float, fy: Float, cx: Float, cy: Float, crop: Float): Boolean {
        val q = Quat.IDENTITY.slerp(corr, scale)
        q.toRotMat3(rotScratch)
        Mat3.buildUvHomography(rotScratch, fx, fy, cx, cy, crop, testMat, 0)
        var i = 0
        while (i < TEST_UV.size) {
            if (!Mat3.projectInside(testMat, 0, TEST_UV[i], TEST_UV[i + 1], SAFE_MIN, SAFE_MAX)) return false
            i += 2
        }
        return true
    }
}
