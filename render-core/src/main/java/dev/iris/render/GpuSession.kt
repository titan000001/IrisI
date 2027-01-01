package dev.iris.render

import android.content.res.AssetManager
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import dev.iris.camera.*
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** The GL looper serializes input, preview, codec swaps and the encoder EOS barrier. */
internal class GpuSession(
    private val plan: RenderPlan, assets: AssetManager, private val load: (LutAsset) -> CubeLut,
) : RenderSession, LightPaintSession {
    private val preview = PreviewPass(plan, assets)
    private var paint: LightPaintAccumulator? = null
    private var interval: IntervalClock? = null
    private val thread = HandlerThread("Iris-GL").apply { start() }
    private val handler = Handler(thread.looper)
    private val pending = AtomicInteger()
    private val rejected = AtomicLong()
    private val pipeline = plan.pipeline
    private val profile = plan.option?.profile ?: ColorProfile.REC_709
    private val egl = EglOutputs()
    private lateinit var shader: GradeProgram
    private var packed: P010Output? = null
    private var codecDrops = 0L
    private var texture: SurfaceTexture? = null
    override var cameraSurface: Surface? = null
        private set
    @Volatile private var closed = false
    @Volatile private var error: Throwable? = null
    private var startNs = Long.MAX_VALUE
    private var lastTimestamp = 0L
    private val timeline = RecordingClock()
    private var offset = plan.cleanTimestampOffsetNs
    @Volatile override var lastEncodedNs = 0L
        private set
    private var submitted = 0L
    private var gaps = 0L
    private var frameMs = 0f
    private fun displayReady() = !closed && plan.display.isValid
    private var times = SubmissionTimes()
    private var previewStartNs = 0L
    private var previewRejects = 0L
    private var pacing = PreviewPacing(plan.option?.fps)
    private var knownClock = plan.monotonicSource

    /** Wall time on the GL thread including any blocking swaps/readbacks, not GPU timer queries. */
    private class SubmissionTimes {
        var frames = 0L
        var upload = 0L
        var encode = 0L
        var attempts = 0L
        var display = 0L
        var swaps = 0L
        var total = 0L
        private fun mean(ns: Long, count: Long) = if (count == 0L) null else ns / 1e6 / count
        override fun toString() = "frames=$frames meanFrameMs=" + mean(total, frames) +
            " meanUploadMs=" + mean(upload, frames) + " encodeAttempts=$attempts meanEncodeMs=" + mean(encode, attempts) +
            " displays=$swaps meanDisplayMs=" + mean(display, swaps)
    }
    private var reportedNs = 0L
    private var reportedZoom = 1f
    private var baked = false

    init {
        try {
            sync {
                egl.init(plan)
                shader = GradeProgram(plan, assets)
                paint = plan.lightPaintSize?.let { LightPaintAccumulator(assets, it, plan.onFrameCount) }
                packed = plan.p010?.let { P010Output(assets, requireNotNull(plan.option), it) }
                if (pipeline == VideoPipelineMode.CLEAN_GPU) {
                    val stream = shader.cameraTexture()
                    texture = stream
                    cameraSurface = Surface(stream)
                    stream.setOnFrameAvailableListener({
                        if (!closed && error == null) guarded {
                            val now = System.nanoTime()
                            shader.upload(stream)
                            draw(stream.timestamp + offset, now)
                        }
                    }, handler)
                }
            }
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    private fun <T> sync(action: () -> T): T {
        val task = FutureTask<T> { action() }
        check(handler.post(task)) { "Render thread closed" }
        return try {
            task.get(8, TimeUnit.SECONDS)
        } catch (timeout: TimeoutException) {
            Log.e(VERIFY, "GPU $pipeline timed out, pending=" + pending.get() +
                " render stack=" + thread.stackTrace.joinToString(" <- "))
            throw timeout
        }
    }

    private inline fun guarded(action: () -> Unit) {
        try {
            action()
        } catch (failure: Throwable) {
            error = failure
            Log.e(VERIFY, "GPU $pipeline failed", failure)
        }
    }

    @Synchronized override fun submitRaw(frame: BayerFrame) {
        if (closed || error != null || pending.get() >= 2) {
            rejected.incrementAndGet()
            frame.close()
            return
        }
        pending.incrementAndGet()
        val accepted = handler.post {
            guarded {
                val now = System.nanoTime()
                try {
                    frame.use {
                        if (closed || error != null) return@guarded
                        shader.upload(frame)
                    }
                } finally {
                    pending.decrementAndGet()
                }
                draw(frame.timestampNs, now)
            }
        }
        if (!accepted) {
            pending.decrementAndGet()
            frame.close()
        }
    }

    override fun changeInput(option: VideoOption, facing: Facing, deviceDegrees: Int, trackDegrees: Int,
                             offsetNs: Long) = sync {
        checkHealth()
        check(option.pipeline == pipeline && option.profile == profile)
        packed?.drain(::delivered)
        shader.changeInput(option, facing, deviceDegrees, trackDegrees)
        texture?.setDefaultBufferSize(option.inputSize.width, option.inputSize.height)
        offset = offsetNs
        timeline.resetProducer()
        // A replacement camera may have a different timestamp source.
        if (startNs != Long.MAX_VALUE) knownClock = false
        resetPreviewTiming()
    }

    private fun delivered(timestamp: Long, accepted: Boolean) {
        if (accepted) {
            submitted++
            lastEncodedNs = timestamp
        } else codecDrops++
    }

    private fun draw(sourceNs: Long, now: Long) {
        val uploaded = System.nanoTime()
        if (startNs == Long.MAX_VALUE && !displayReady()) return
        val timestamp = if (startNs != Long.MAX_VALUE && interval == null)
            timeline.pts(sourceNs, now, lastTimestamp) else sourceNs
        if (timestamp <= lastTimestamp) return
        val zoom = plan.videoZoom?.invoke(now) ?: 1f
        shader.videoZoom = zoom
        shader.verifyGrade()
        val looks = plan.looks()
        shader.select(looks.activeLut, load)
        val clock = interval
        baked = plan.timelapseIntervalMs == null && looks.bakeFor(profile)
        if (lastTimestamp != 0L && clock == null) {
            val fps = plan.option?.fps ?: 0
            val intervals = ((timestamp - lastTimestamp) * fps + 500_000_000L) / 1_000_000_000L
            gaps += (intervals - 1).coerceAtLeast(0)
        }
        lastTimestamp = timestamp
        // Queue the live image before the codec window or P010 readback can block
        // this thread. The encoder still receives the same input, grade and PTS.
        if (displayReady()) {
            val displayStart = System.nanoTime()
            preview.draw(shader, looks.activeLut != null && paint == null, paint?.update(shader), now)
            if (displayReady()) {
                val sample = knownClock && startNs != Long.MAX_VALUE && times.swaps % 15L == 0L
                val before = if (sample) System.nanoTime() else 0L
                egl.swap()
                val after = System.nanoTime()
                pacing.swapped(sourceNs, after)
                if (sample && sourceNs in 1..before) {
                    Log.i(VERIFY, "RecordingSwap sourceNs=$sourceNs beforeNs=$before afterNs=$after")
                }
                times.swaps++
            } else if (startNs == Long.MAX_VALUE) return
            times.display += System.nanoTime() - displayStart
        } else if (startNs == Long.MAX_VALUE) return
        if (timestamp >= startNs && (clock == null || clock.due(timestamp))) {
            val encodeStart = System.nanoTime()
            val pts = clock?.ptsNs(submitted) ?: timestamp
            val before = submitted
            val pack = packed
            if (pack != null) {
                pack.submit(shader, baked, times.attempts == 0L, pts, ::delivered)
            } else {
                egl.bind(true)
                shader.draw(true, baked, submitted == 0L)
                egl.swap(pts)
                delivered(pts, true)
                egl.bind(false)
            }
            times.attempts++
            times.encode += System.nanoTime() - encodeStart
            if (clock != null && submitted > before) {
                plan.onFrameCount(submitted)
                if (submitted <= 6 || submitted % 60 == 0L) {
                    Log.i(VERIFY, "Timelapse GPU frame=$submitted sourceNs=$timestamp ptsNs=$pts profile=$profile")
                }
            }
        }
        val elapsed = System.nanoTime() - now
        times.frames++
        times.upload += uploaded - now
        times.total += elapsed
        frameMs = elapsed / 1e6f
        if (startNs == Long.MAX_VALUE) {
            if (previewStartNs == 0L) previewStartNs = now
            val window = now + elapsed - previewStartNs
            if (window >= 3_000_000_000L) {
                val drops = rejected.get()
                Log.i(VERIFY, "Preview $pipeline $profile swapFps=${times.swaps * 1e9 / window} " +
                    "rejected=${drops - previewRejects} $pacing $times")
                pacing.clearWindow()
                previewRejects = drops
                previewStartNs = now + elapsed
                times = SubmissionTimes()
            }
        }
        if (now - reportedNs >= 250_000_000L || reportedNs == 0L) {
            val stats = stats()
            if (reportedNs == 0L) Log.i(VERIFY, "GPU first frame $stats timestampNs=$timestamp")
            // Compare with the previous report so a ramp that settled between reports is visible.
            if (reportedZoom != zoom || (reportedNs == 0L && zoom != 1f)) {
                Log.i(VERIFY, "Video crop zoom=$zoom timestampNs=$timestamp recording=${timestamp >= startNs} pipeline=$pipeline")
                reportedZoom = zoom
            }
            reportedNs = now
            plan.onStats(stats)
        }
    }

    private fun stats() = GpuTelemetry(pipeline, shader.input,
        plan.option?.size ?: plan.lightPaintSize ?: plan.preview.size, submitted,
        if (interval != null) codecDrops else maxOf(gaps, rejected.get()) + codecDrops,
        frameMs, packed?.bits ?: egl.bits, profile, baked, lastTimestamp, shader.gradeVerified, shader.videoZoom)

    override fun checkHealth() {
        error?.let { throw IllegalStateException("GPU $pipeline failed: " + it.message, it) }
    }

    private fun painting(): LightPaintAccumulator {
        checkHealth()
        return checkNotNull(paint) { "No light painting stream" }
    }

    override fun startLightPaint(blend: LightPaintBlendMode) = sync { painting().start(blend) }
    override fun pauseLightPaint() = sync { painting().pause() }
    override fun resetLightPaint() = sync { painting().reset() }
    override fun readLightPaint() = sync { painting().read() }

    override fun beginRecording() = sync {
        checkHealth()
        check((plan.encoder != null || packed != null) && startNs == Long.MAX_VALUE)
        codecDrops = 0L
        times = SubmissionTimes()
        // Keep the last idle swap so start-up stalls are included in the first gap.
        pacing.clearWindow()
        interval = plan.timelapseIntervalMs?.let { IntervalClock(it, requireNotNull(plan.option).fps) }
        packed?.begin(realtime = interval == null)
        startNs = System.nanoTime()
        lastTimestamp = 0L
        gaps = 0L
        submitted = 0L
        rejected.set(0)
        reportedNs = 0L
    }

    private fun resetPreviewTiming() {
        if (startNs != Long.MAX_VALUE) return
        pacing = PreviewPacing(plan.option?.fps)
        times = SubmissionTimes()
        previewStartNs = 0L
        previewRejects = rejected.get()
    }

    override fun endRecording() = sync {
        startNs = Long.MAX_VALUE
        checkHealth()
        packed?.end(::delivered)
        Log.i(VERIFY, "RecordingPreview $pipeline $profile swapFps=${pacing.swapFps} " +
            "rejected=${rejected.get()} $pacing $times")
        Log.i(VERIFY, "GL submission $pipeline $times rejected=" + rejected.get() + " gaps=$gaps codecDrops=$codecDrops")
        resetPreviewTiming()
        stats().also { Log.i(VERIFY, "GPU EOS $it") }
    }

    override fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
        }
        try {
            sync {
                texture?.setOnFrameAvailableListener(null)
                runCatching { packed?.close() }.onFailure { Log.e(VERIFY, "P010 close failed", it) }
                // Retire in-flight window draws before the next owner allocates its RAW buffers.
                if (::shader.isInitialized) android.opengl.GLES30.glFinish()
                cameraSurface?.release()
                texture?.release()
                egl.close()
            }
        } finally {
            thread.quitSafely()
        }
    }
}
