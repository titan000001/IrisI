package dev.iris.camera

import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * Logarithmic frame-paced zoom engine for smooth mid-recording lens switching:
 * - Preset taps: 300 ms cubic ease-in-out in log-zoom space.
 * - Interactive pinch/dial drags: 35 ms exponential follow.
 * - Configurable physical handoff deadbands derived from discovered optical breakpoints.
 */
class SmoothZoomController(
    private val minZoom: Float,
    private val maxZoom: Float,
    private val handoffBoundaries: List<Float> = emptyList(),
    private val onZoomStep: (zoomRatio: Float, ramping: Boolean) -> Unit,
) : Choreographer.FrameCallback {

    companion object {
        private const val EASE_DURATION_MS = 300.0
        private const val TAU_SEC = 0.035
        private const val DEADBAND_FRACTION = 0.03f
    }

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var lastFrameNs = 0L

    var currentZoom: Float = 1.0f.coerceIn(minZoom, maxZoom)
        private set
    private var targetZoom: Float = currentZoom
    private var rampStartZoom: Float = currentZoom
    private var rampStartNs: Long = 0L
    private var usingEaseRamp = false

    @Volatile
    var lockLensRange: ClosedFloatingPointRange<Float>? = null

    private fun clamp(z: Float): Float {
        val base = z.coerceIn(minZoom, maxZoom)
        val lock = lockLensRange
        return if (lock != null) base.coerceIn(lock.start, lock.endInclusive) else base
    }

    fun animateTo(zoom: Float) {
        val zTarget = clamp(zoom)
        rampStartZoom = currentZoom.coerceAtLeast(minZoom)
        targetZoom = zTarget
        rampStartNs = System.nanoTime()
        usingEaseRamp = true
        ensureScheduled()
    }

    fun setInteractiveTarget(zoom: Float) {
        targetZoom = clamp(zoom)
        usingEaseRamp = false
        ensureScheduled()
    }

    fun snapTo(zoom: Float) {
        val z = clamp(zoom)
        currentZoom = z
        targetZoom = z
        usingEaseRamp = false
        stopScheduled()
    }

    private fun ensureScheduled() {
        if (!running) {
            running = true
            lastFrameNs = 0L
            handler.post { Choreographer.getInstance().postFrameCallback(this) }
        }
    }

    private fun stopScheduled() {
        running = false
        handler.post { Choreographer.getInstance().removeFrameCallback(this) }
    }

    internal fun skipDeadband(prev: Float, next: Float, target: Float = targetZoom): Float {
        if (lockLensRange != null || handoffBoundaries.isEmpty()) return next
        for (boundary in handoffBoundaries) {
            val lo = boundary * (1f - DEADBAND_FRACTION)
            val hi = boundary * (1f + DEADBAND_FRACTION)
            if (prev < lo && next in lo..hi && target >= boundary) return hi + 0.01f * boundary
            if (prev > hi && next in lo..hi && target < lo) return lo - 0.01f * boundary
        }
        return next
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dtSec = if (lastFrameNs > 0L) ((frameTimeNanos - lastFrameNs) * 1e-9).coerceIn(0.004, 0.05) else 0.016
        lastFrameNs = frameTimeNanos

        val prev = currentZoom
        val nextRaw: Float
        val done: Boolean

        if (usingEaseRamp) {
            val elapsedMs = (frameTimeNanos - rampStartNs) * 1e-6
            val u = (elapsedMs / EASE_DURATION_MS).coerceIn(0.0, 1.0)
            val ease = if (u < 0.5) 4.0 * u * u * u else 1.0 - (-2.0 * u + 2.0).pow(3.0) / 2.0
            val l0 = ln(rampStartZoom.toDouble())
            val l1 = ln(targetZoom.toDouble())
            nextRaw = exp(l0 + (l1 - l0) * ease).toFloat()
            done = u >= 1.0
        } else {
            val alpha = (1.0 - exp(-dtSec / TAU_SEC)).toFloat()
            val l0 = ln(prev.toDouble())
            val l1 = ln(targetZoom.toDouble())
            nextRaw = exp(l0 + (l1 - l0) * alpha).toFloat()
            done = abs(nextRaw - targetZoom) < 0.008f
        }

        val next = clamp(if (done) targetZoom else skipDeadband(prev, nextRaw))
        currentZoom = next
        onZoomStep(next, !done)

        if (done) {
            running = false
        } else {
            Choreographer.getInstance().postFrameCallback(this)
        }
    }
}
