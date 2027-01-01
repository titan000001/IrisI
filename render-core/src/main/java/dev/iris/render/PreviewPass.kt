package dev.iris.render

import android.content.res.AssetManager
import android.opengl.GLES30.*
import android.util.Log
import dev.iris.camera.*
import java.nio.ByteBuffer

/** Owned by one EGL context. Units 0..2 belong to GradeProgram, 3..4 to the P010 packer. */
internal class ColorTarget(val size: Dimensions, format: Int = GL_RGBA8) {
    val texture: Int
    val framebuffer: Int

    init {
        val ids = IntArray(1)
        glGenTextures(1, ids, 0)
        texture = ids[0]
        glActiveTexture(GL_TEXTURE5)
        glBindTexture(GL_TEXTURE_2D, texture)
        glTexStorage2D(GL_TEXTURE_2D, 1, format, size.width, size.height)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glGenFramebuffers(1, ids, 0)
        framebuffer = ids[0]
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
            "Framebuffer unavailable for $size GL=" + glGetError()
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    fun sample() {
        glActiveTexture(GL_TEXTURE5)
        glBindTexture(GL_TEXTURE_2D, texture)
    }
}

/** Only the display uses this pass. Neither P010 nor the RGB10 window ever sees these shaders. */
internal class PreviewPass(private val plan: RenderPlan, private val assets: AssetManager) {
    private val view = plan.preview.size
    private val clean by lazy { ColorTarget(view) }
    private val sampler by lazy { HistogramSampler(plan.onHistogram) }
    private val program by lazy { linkProgram(assets, "monitor.frag") }
    private val locations = mutableMapOf<String, Int>()
    private fun loc(name: String) = locations.getOrPut(name) { glGetUniformLocation(program, name) }
    private var last = MonitoringSettings()

    fun draw(shader: GradeProgram, lut: Boolean, paint: ColorTarget?, now: Long) {
        val settings = plan.monitoring()
        if (last != settings) {
            Log.i(VERIFY, "GPU preview $settings")
            last = settings
        }
        val effects = settings.showZebras || settings.showFocusPeaking || settings.showFalseColor
        val includeScopes = settings.scopeMode != ScopeMode.HISTOGRAM
        val sample = settings.showHistogram && sampler.ready(now, includeScopes)
        if (paint == null && !effects && !sample) {
            shader.draw(false, lut)
            return
        }
        val source = paint ?: clean.also {
            glBindFramebuffer(GL_FRAMEBUFFER, it.framebuffer)
            shader.draw(false, lut)
        }
        if (sample) sampler.sample(source, now)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, view.width, view.height)
        glUseProgram(program)
        source.sample()
        glUniform1i(loc("imageTex"), 5)
        glUniform2f(loc("crop"), 1f, 1f)
        // A graded preview is already oriented. An accumulated image is still in sensor order.
        glUniform1i(loc("turns"), if (paint != null) shader.previewTurns else 0)
        glUniform1i(loc("mirror"), if (paint != null && plan.preview.facing == Facing.FRONT) 1 else 0)
        glUniform1i(loc("topDown"), if (paint != null) 1 else 0)
        glUniform1i(loc("peak"), if (settings.showFocusPeaking) 1 else 0)
        glUniform1i(loc("falseColor"), if (settings.showFalseColor) 1 else 0)
        glUniform1i(loc("isHlg"), if (plan.option?.profile == ColorProfile.HLG_10BIT) 1 else 0)
        glUniform1f(loc("peakThreshold"), settings.peakingSensitivity.thresholdSquared)
        val (pr, pg, pb) = when (settings.peakingColor) {
            PeakingColor.CYAN -> Triple(0.0f, 1.0f, 0.68f)
            PeakingColor.GREEN -> Triple(0.20f, 1.0f, 0.25f)
            PeakingColor.RED -> Triple(1.0f, 0.22f, 0.22f)
            PeakingColor.YELLOW -> Triple(1.0f, 0.88f, 0.12f)
        }
        glUniform3f(loc("peakColor"), pr, pg, pb)
        glUniform1f(loc("threshold"), if (settings.showZebras)
            MonitoringMath.zebraThreshold(settings.zebraThresholdIre) else 2f)
        glUniform1f(loc("phase"), (now % 500_000_000L) / 500_000_000f)
        glDrawArrays(GL_TRIANGLES, 0, 3)
        shader.bind()
        val error = glGetError()
        check(error == GL_NO_ERROR) { "Monitoring GL error $error" }
    }
}

/** Never wait for a histogram. The PBO is mapped on a later frame only after the fence signals. */
private class HistogramSampler(private val emit: (HistogramData) -> Unit) {
    private val size = Dimensions(160, 120)
    private val target = ColorTarget(size)
    private val bytes = size.width * size.height * 4
    private val pbo = IntArray(1)
    private var fence = 0L
    private val cadence = HistogramCadence()
    private var lastLog = 0L

    init {
        glGenBuffers(1, pbo, 0)
        glBindBuffer(GL_PIXEL_PACK_BUFFER, pbo[0])
        glBufferData(GL_PIXEL_PACK_BUFFER, bytes, null, GL_STREAM_READ)
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
    }

    // Retire the last readback even when this frame can go straight to the display.
    fun ready(now: Long, includeScopes: Boolean): Boolean {
        if (fence != 0L) {
            when (glClientWaitSync(fence, 0, 0L)) {
                GL_TIMEOUT_EXPIRED -> return false
                GL_WAIT_FAILED -> error("Histogram fence failed")
            }
            glDeleteSync(fence)
            fence = 0L
            glBindBuffer(GL_PIXEL_PACK_BUFFER, pbo[0])
            val pixels = glMapBufferRange(GL_PIXEL_PACK_BUFFER, 0, bytes, GL_MAP_READ_BIT) as ByteBuffer
            val data = MonitoringMath.histogram(pixels, size.width, size.height, includeScopes)
            val valid = glUnmapBuffer(GL_PIXEL_PACK_BUFFER)
            glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
            if (valid) {
                emit(data)
                if (lastLog == 0L || now - lastLog >= 2_000_000_000L) {
                    val sums = listOf(data.luma, data.red, data.green, data.blue).map { it.sum() }
                    Log.i(VERIFY, "Histogram size=$size sums(YRGB)=$sums occupiedY=" + data.luma.count { it > 0f } +
                        " scopeCols=${data.scopeColumns}")
                    lastLog = now
                }
            }
        }
        return cadence.due(now)
    }

    fun sample(source: ColorTarget, now: Long) {
        cadence.submitted(now)
        glBindFramebuffer(GL_READ_FRAMEBUFFER, source.framebuffer)
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, target.framebuffer)
        glBlitFramebuffer(0, 0, source.size.width, source.size.height, 0, 0, size.width, size.height,
            GL_COLOR_BUFFER_BIT, GL_LINEAR)
        glBindFramebuffer(GL_READ_FRAMEBUFFER, target.framebuffer)
        glBindBuffer(GL_PIXEL_PACK_BUFFER, pbo[0])
        glReadPixels(0, 0, size.width, size.height, GL_RGBA, GL_UNSIGNED_BYTE, 0)
        fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
    }
}

internal class HistogramCadence {
    private var last: Long? = null
    fun due(now: Long) = last?.let { now - it >= 75_000_000L } ?: true
    fun submitted(now: Long) { last = now }
}
