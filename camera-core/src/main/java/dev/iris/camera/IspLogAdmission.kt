package dev.iris.camera

import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.params.TonemapCurve
import android.util.Log
import kotlin.math.abs

/** Checks the HAL's reported response, not sensor latitude or encoded pixel conformance. */
internal class IspLogAdmission(points: Int, private val clockNanos: () -> Long = System::nanoTime) {
    val requestedCurve: FloatArray = IrisLogTransfer.contrastCurve(points.coerceAtMost(4096))
    val curve by lazy { TonemapCurve(requestedCurve, requestedCurve, requestedCurve) }

    fun apply(builder: CaptureRequest.Builder) {
        builder.set(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE)
        builder.set(CaptureRequest.TONEMAP_CURVE, curve)
    }

    @Synchronized fun observe(result: CaptureResult): Boolean {
        val mode = result[CaptureResult.TONEMAP_MODE]
        val returned = result[CaptureResult.TONEMAP_CURVE]
        val channels = listOf(TonemapCurve.CHANNEL_RED, TonemapCurve.CHANNEL_GREEN,
            TonemapCurve.CHANNEL_BLUE).map { channel ->
            returned?.let { data ->
                FloatArray(data.getPointCount(channel) * 2).also { data.copyColorCurve(channel, it, 0) }
            }
        }
        val initial = lastResponseNanos == null
        val previous = matchingResponse
        observe(mode == CaptureResult.TONEMAP_MODE_CONTRAST_CURVE, channels)
        if (initial || previous != matchingResponse || (recording && recordingResponses == 1)) {
            Log.i(VERIFY, "IspLogAdmission frame=${result.frameNumber} mode=$mode " +
                "requestedPoints=${requestedCurve.size / 2} returnedPoints=${channels.map { it?.size?.div(2) }} " +
                "rgbMatch=$matchingResponse recording=$recording")
        }
        return confirmed
    }

    private var matchingResponse = false
    private var lastResponseNanos: Long? = null
    // A response from an idle/stalled session must not authorize a new recording.
    val confirmed: Boolean
        @Synchronized get() = matchingResponse && lastResponseNanos?.let {
            clockNanos() - it in 0..2_000_000_000L
        } == true
    @Volatile var recordingViolation: Boolean = false
        private set
    private var recording = false
    private var recordingResponses = 0

    @Synchronized fun observe(contrastCurveMode: Boolean, channels: List<FloatArray?>) {
        lastResponseNanos = clockNanos()
        matchingResponse = contrastCurveMode && channels.size == 3 && channels.all { matches(it) }
        if (recording) recordingResponses++
        if (recording && !confirmed) recordingViolation = true
    }

    @Synchronized fun beginRecording() {
        check(confirmed) { "Camera has not confirmed the requested LOG tone curve; recording refused" }
        check(!recording) { "LOG recording is already active" }
        recordingViolation = false
        recordingResponses = 0
        recording = true
    }

    /** Freeze the capture-time verdict before subsequent preview responses can change it. */
    @Synchronized fun endRecording(): Boolean {
        val verified = recording && recordingResponses > 0 && confirmed && !recordingViolation
        if (recording && !verified) recordingViolation = true
        recording = false
        return verified
    }

    private fun matches(actual: FloatArray?): Boolean {
        if (actual == null || actual.size < 4 || actual.size % 2 != 0) return false
        if (actual.any { !it.isFinite() || it !in 0f..1f }) return false
        if (actual[0] != 0f || actual[actual.size - 2] != 1f) return false
        for (i in 2 until actual.size step 2) {
            if (actual[i] <= actual[i - 2] || actual[i + 1] < actual[i - 1]) return false
        }
        // Compare both sets of knots: a sparse returned identity curve must not pass.
        return closeAtKnots(actual, requestedCurve) && closeAtKnots(requestedCurve, actual)
    }

    private fun closeAtKnots(knots: FloatArray, curve: FloatArray): Boolean {
        var segment = 0
        for (i in knots.indices step 2) {
            val x = knots[i]
            while (segment + 4 < curve.size && curve[segment + 2] < x) segment += 2
            val t = (x - curve[segment]) / (curve[segment + 2] - curve[segment])
            val y = curve[segment + 1] + t * (curve[segment + 3] - curve[segment + 1])
            if (abs(y - knots[i + 1]) > 0.01f) return false
        }
        return true
    }
}
