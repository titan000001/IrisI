package dev.iris.render

import android.content.res.AssetManager
import android.opengl.GLES30.*
import android.util.Log
import dev.iris.camera.ColorProfile
import dev.iris.camera.P010Sink
import dev.iris.camera.VideoOption
import dev.iris.camera.VideoPipelineMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

/** For encoders that accept P010 but lack a recordable 10-bit window config. */
internal class P010Output(assets: AssetManager, option: VideoOption, private val sink: P010Sink) {
    private val raw = option.pipeline == VideoPipelineMode.RAW_ISP
    private val width = option.size.width
    private val height = option.size.height
    private val packWidth = width / 2
    private val packHeight = height + height / 2
    private val bytes = width * height * 3
    private val transfer by lazy { ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN) }
    private val buffers = IntArray(2)
    private var pending = -1
    private var pendingNs = 0L
    private val copy = FrameCopy()
    @Volatile private var waitNs = 0L
    private var asynchronous = false
    @Volatile private var count = 0L
    @Volatile private var issueNs = 0L
    @Volatile private var mapNs = 0L
    @Volatile private var sinkNs = 0L
    private val targets = IntArray(2)
    private val pack = linkProgram(assets, "pack.frag")
    val bits: Int
    private var logged = false

    init {
        require(width % 2 == 0 && height % 2 == 0)
        val textures = IntArray(2)
        glGenTextures(2, textures, 0)
        glGenFramebuffers(2, targets, 0)
        fun target(index: Int, format: Int, w: Int, h: Int) {
            glActiveTexture(GL_TEXTURE3 + index)
            glBindTexture(GL_TEXTURE_2D, textures[index])
            glTexStorage2D(GL_TEXTURE_2D, 1, format, w, h)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glBindFramebuffer(GL_FRAMEBUFFER, targets[index])
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[index], 0)
            check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
                "P010 incomplete framebuffer $index GL=" + glGetError()
            }
        }
        target(0, GL_RGB10_A2, width, height)
        val v = IntArray(1)
        bits = listOf(GL_RED_BITS, GL_GREEN_BITS, GL_BLUE_BITS).minOf { glGetIntegerv(it, v, 0); v[0] }
        check(bits == 10) { "P010 requires a ten-bit grade, got $bits" }
        target(1, GL_RGBA8, packWidth, packHeight)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glGetIntegerv(GL_CURRENT_PROGRAM, v, 0)
        glUseProgram(pack)
        glUniform1i(glGetUniformLocation(pack, "graded"), 3)
        val hlg = option.profile == ColorProfile.HLG_10BIT
        val weights = glGetUniformLocation(pack, "luma")
        if (hlg) glUniform3f(weights, .2627f, .6780f, .0593f)
        else glUniform3f(weights, .2126f, .7152f, .0722f)
        glUseProgram(v[0])
        Log.i(VERIFY, "P010 FBO bits=$bits range=limited BT2020=$hlg size=" + option.size)
    }

    // Allocate only while recording. Keep the direct path for small or sparse frames.
    fun begin(realtime: Boolean) {
        check(pending == -1)
        count = 0L
        issueNs = 0L
        mapNs = 0L
        sinkNs = 0L
        waitNs = 0L
        logged = false
        if (!realtime || width * height < 1920 * 1080 || (!raw && width * height == 1920 * 1080)) return
        glGenBuffers(2, buffers, 0)
        for (id in buffers) {
            glBindBuffer(GL_PIXEL_PACK_BUFFER, id)
            glBufferData(GL_PIXEL_PACK_BUFFER, bytes, null, GL_STREAM_READ)
            val error = glGetError()
            glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
            if (error != GL_NO_ERROR) {
                glDeleteBuffers(2, buffers, 0)
                Log.w(VERIFY, "P010 readback allocation failed GL=$error, using direct transfer")
                return
            }
        }
        asynchronous = true
    }

    // The timestamp belongs to the buffer being consumed. Mapping only the previous
    // buffer after issuing the new read lets the driver process the new frame during copy.
    fun submit(shader: GradeProgram, bake: Boolean, compare: Boolean, timestamp: Long,
               delivered: (Long, Boolean) -> Unit) {
        val start = System.nanoTime()
        val priorWait = waitNs
        glBindFramebuffer(GL_FRAMEBUFFER, targets[0])
        shader.draw(true, bake, compare)
        glBindFramebuffer(GL_FRAMEBUFFER, targets[1])
        glUseProgram(pack)
        glViewport(0, 0, packWidth, packHeight)
        glDrawArrays(GL_TRIANGLES, 0, 3)
        val next = if (pending == 0) 1 else 0
        if (asynchronous) {
            // The previous copy can overlap the next preview and grade. Reclaim
            // its mapping on this GL thread before writing to that PBO again.
            finishCopy(delivered)
            glBindBuffer(GL_PIXEL_PACK_BUFFER, buffers[next])
            glReadPixels(0, 0, packWidth, packHeight, GL_RGBA, GL_UNSIGNED_BYTE, 0)
            glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
            glFlush()
        } else {
            transfer.clear()
            glReadPixels(0, 0, packWidth, packHeight, GL_RGBA, GL_UNSIGNED_BYTE, transfer)
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        shader.bind()
        val error = glGetError()
        check(error == GL_NO_ERROR) { "P010 pack GL error $error" }
        issueNs += System.nanoTime() - start - (waitNs - priorWait)
        count++
        if (asynchronous) {
            consumePending(delivered)
            pending = next
            pendingNs = timestamp
        } else delivered(timestamp, send(transfer, timestamp))
    }

    private fun consumePending(delivered: (Long, Boolean) -> Unit) {
        if (pending < 0) return
        val start = System.nanoTime()
        glBindBuffer(GL_PIXEL_PACK_BUFFER, buffers[pending])
        try {
            // GL_MAP_READ_BIT synchronizes prior writes to this buffer only.
            val pixels = glMapBufferRange(GL_PIXEL_PACK_BUFFER, 0, bytes, GL_MAP_READ_BIT) as? ByteBuffer
                ?: error("P010 map failed GL=" + glGetError())
            mapNs += System.nanoTime() - start
            val timestamp = pendingNs
            pixels.order(ByteOrder.LITTLE_ENDIAN)
            try {
                copy.start(buffers[pending], timestamp) { send(pixels, timestamp) }
            } catch (failure: Throwable) {
                unmap()
                throw failure
            }
            pending = -1
        } finally {
            glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
        }
    }

    private fun unmap() {
        check(glUnmapBuffer(GL_PIXEL_PACK_BUFFER)) { "Invalid P010 readback" }
    }

    private fun finishCopy(delivered: (Long, Boolean) -> Unit) {
        val start = System.nanoTime()
        copy.finish({ id ->
            glBindBuffer(GL_PIXEL_PACK_BUFFER, id)
            try { unmap() } finally { glBindBuffer(GL_PIXEL_PACK_BUFFER, 0) }
        }, delivered)
        waitNs += System.nanoTime() - start
    }

    fun drain(delivered: (Long, Boolean) -> Unit) {
        finishCopy(delivered)
        consumePending(delivered)
        finishCopy(delivered)
    }

    fun close() {
        try { finishCopy { _, _ -> } } finally { copy.close() }
    }

    fun end(delivered: (Long, Boolean) -> Unit) {
        drain(delivered)
        fun mean(ns: Long) = ns / 1e6 / count.coerceAtLeast(1L)
        Log.i(VERIFY, "P010 timing async=$asynchronous frames=$count meanIssueMs=" + mean(issueNs) +
            " meanMapMs=" + mean(mapNs) + " meanSinkMs=" + mean(sinkNs) + " meanCopyWaitMs=" + mean(waitNs))
        if (asynchronous) glDeleteBuffers(2, buffers, 0)
        asynchronous = false
    }

    internal data class Timing(
        val count: Long, val issueNs: Long, val mapNs: Long, val sinkNs: Long, val waitNs: Long,
    )

    internal fun timing() = Timing(count, issueNs, mapNs, sinkNs, waitNs)

    private fun send(pixels: ByteBuffer, timestamp: Long): Boolean {
        if (!logged) {
            val y = pixels.getShort(width * height + width).toInt().ushr(6) and 1023
            Log.i(VERIFY, "P010 packed bytes=$bytes centerY10=$y timestampNs=$timestamp async=$asynchronous")
            logged = true
        }
        val start = System.nanoTime()
        val accepted = sink.submit(pixels, timestamp)
        sinkNs += System.nanoTime() - start
        return accepted
    }
}

/** One mapped buffer at most. Only the owner thread releases mappings and reports delivery. */
internal class FrameCopy : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Iris-P010") }
    private var task: CompletableFuture<Boolean>? = null
    private var buffer = 0
    private var pts = 0L

    fun start(id: Int, timestamp: Long, submit: () -> Boolean) {
        check(task == null)
        buffer = id
        pts = timestamp
        task = CompletableFuture.supplyAsync({ submit() }, worker)
    }

    fun finish(release: (Int) -> Unit, delivered: (Long, Boolean) -> Unit) {
        val active = task ?: return
        // join is uninterruptible: the mapped pointer must outlive the worker read.
        val result = try { active.join() } finally {
            task = null
            release(buffer)
        }
        delivered(pts, result)
    }

    override fun close() = worker.shutdown()
}
