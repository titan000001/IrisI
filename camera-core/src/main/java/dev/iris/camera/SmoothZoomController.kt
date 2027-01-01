package dev.iris.camera

import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/** Smooth relative changes in field of view independently of the input event rate. */
internal fun followZoom(previous: Float, target: Float, seconds: Double): Float {
    if (previous == target) return target
    val delta = ln(target.toDouble() / previous)
    if (abs(delta) < 0.001) return target
    val alpha = 1.0 - exp(-seconds / 0.035)
    // A lifted finger or reset can jump the target by several stops in a single event.
    val step = (delta * alpha).coerceIn(-4.5 * seconds, 4.5 * seconds)
    return (previous * exp(step)).toFloat().coerceIn(minOf(previous, target), maxOf(previous, target))
}

/** Single writer on the frame thread. Skipping input events cannot queue stale zoom steps. */
internal class FrameZoom(initial: Float = 1f) {
    @Volatile var target = initial
    @Volatile var applied = initial
        private set
    private var lastNs = 0L

    fun sample(nowNs: Long): Float {
        val seconds = if (lastNs == 0L) 1.0 / 60.0 else ((nowNs - lastNs) * 1e-9).coerceIn(0.0, 0.05)
        lastNs = maxOf(nowNs, lastNs)
        applied = followZoom(applied, target, seconds)
        return applied
    }
}

/** Do not overshoot a target on a boundary or reverse a ramp after clearing a deadband. */
internal fun zoomStep(prev: Float, next: Float, target: Float, boundaries: List<Float>): Float {
    val forward = target >= prev
    var step = next.coerceIn(minOf(prev, target), maxOf(prev, target))
    for (boundary in boundaries) {
        if (!boundary.isFinite() || boundary <= 0f) continue
        val lo = boundary * 0.97f
        val hi = boundary * 1.03f
        if (step !in lo..hi) continue
        if (forward && prev < lo && target >= boundary) step = minOf(target, hi + 0.01f * boundary)
        if (!forward && prev > hi && target < lo) step = maxOf(target, lo - 0.01f * boundary)
    }
    return step
}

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
    }

    init { require(minZoom.isFinite() && maxZoom.isFinite() && minZoom > 0f && minZoom <= maxZoom) }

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
        val base = (if (z.isFinite()) z else currentZoom).coerceIn(minZoom, maxZoom)
        val lock = lockLensRange ?: return base
        val low = maxOf(lock.start, minZoom)
        val high = minOf(lock.endInclusive, maxZoom)
        return if (low <= high) base.coerceIn(low, high) else base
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
        return zoomStep(prev, next, target, if (lockLensRange == null) handoffBoundaries else emptyList())
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dtSec = if (lastFrameNs > 0L) ((frameTimeNanos - lastFrameNs) * 1e-9).coerceIn(0.004, 0.05) else 0.016
        lastFrameNs = frameTimeNanos
        targetZoom = clamp(targetZoom)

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
            nextRaw = followZoom(prev, targetZoom, dtSec)
            done = nextRaw == targetZoom
        }

        val next = clamp(if (done) targetZoom else skipDeadband(prev, nextRaw))
        currentZoom = next
        val finished = done || next == targetZoom
        if (finished) running = false
        onZoomStep(next, !finished)
        if (!finished && running) Choreographer.getInstance().postFrameCallback(this)
    }
}
