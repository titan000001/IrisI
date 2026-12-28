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
    private val pipeline = plan.option?.pipeline ?: VideoPipelineMode.CLEAN_GPU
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
    private var reportedNs = 0L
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
        shader.changeInput(option, facing, deviceDegrees, trackDegrees)
        texture?.setDefaultBufferSize(option.inputSize.width, option.inputSize.height)
        offset = offsetNs
        timeline.resetProducer()
    }

    private fun draw(sourceNs: Long, now: Long) {
        val timestamp = if (startNs != Long.MAX_VALUE && interval == null)
            timeline.pts(sourceNs, now, lastTimestamp) else sourceNs
        if (timestamp <= lastTimestamp) return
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
        if (timestamp >= startNs && (clock == null || clock.due(timestamp))) {
            val pts = clock?.ptsNs(submitted) ?: timestamp
            val before = submitted
            val pack = packed
            if (pack != null) {
                if (pack.submit(shader, baked, submitted == 0L, pts)) submitted++ else codecDrops++
            } else {
                egl.bind(true)
                shader.draw(true, baked, submitted == 0L)
                egl.swap(pts)
                submitted++
                egl.bind(false)
            }
            if (submitted > before) lastEncodedNs = pts
            if (clock != null && submitted > before) {
                plan.onFrameCount(submitted)
                if (submitted <= 6 || submitted % 60 == 0L) {
                    Log.i(VERIFY, "Timelapse GPU frame=$submitted sourceNs=$timestamp ptsNs=$pts profile=$profile")
                }
            }
        }
        preview.draw(shader, looks.activeLut != null && paint == null, paint?.update(shader), now)
        egl.swap()
        frameMs = (System.nanoTime() - now) / 1e6f
        if (now - reportedNs >= 250_000_000L || reportedNs == 0L) {
            val stats = stats()
            if (reportedNs == 0L) Log.i(VERIFY, "GPU first frame $stats timestampNs=$timestamp")
            reportedNs = now
            plan.onStats(stats)
        }
    }

    private fun stats() = GpuTelemetry(pipeline, shader.input,
        plan.option?.size ?: plan.lightPaintSize ?: plan.preview.size, submitted,
        if (interval != null) codecDrops else maxOf(gaps, rejected.get()) + codecDrops,
        frameMs, packed?.bits ?: egl.bits, profile, baked, lastTimestamp, shader.gradeVerified)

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
        interval = plan.timelapseIntervalMs?.let { IntervalClock(it, requireNotNull(plan.option).fps) }
        startNs = System.nanoTime()
        lastTimestamp = 0L
        gaps = 0L
        submitted = 0L
        rejected.set(0)
        reportedNs = 0L
    }

    override fun endRecording() = sync {
        startNs = Long.MAX_VALUE
        checkHealth()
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
                cameraSurface?.release()
                texture?.release()
                egl.close()
            }
        } finally {
            thread.quitSafely()
        }
    }
}
