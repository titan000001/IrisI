package dev.iris.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.opengl.GLES30.*
import android.util.Log
import dev.iris.camera.Dimensions
import dev.iris.camera.LightPaintBlendMode
import java.nio.ByteBuffer

/** Two sensor-resolution targets, one sampled while the other is written. Private to the GL looper. */
internal class LightPaintAccumulator(
    assets: AssetManager, private val size: Dimensions, private val report: (Long) -> Unit,
) {
    private val targets = Array(2) { ColorTarget(size, GL_RGB10_A2) }
    private val program = linkProgram(assets, "paint.frag")
    private var frameCount = 0L
    private var blend: LightPaintBlendMode? = null
    private val index get() = (frameCount and 1L).toInt()
    private fun loc(name: String) = glGetUniformLocation(program, name)

    fun start(mode: LightPaintBlendMode) {
        blend = mode
        Log.i(VERIFY, "Light paint GPU mode=$mode sensor=$size startingFrame=$frameCount")
    }

    fun pause() { blend = null }

    fun reset() {
        pause()
        // The next draw ignores both stale attachments via firstFrame.
        frameCount = 0L
        report(0L)
    }

    fun update(shader: GradeProgram): ColorTarget? {
        val mode = blend ?: return targets[index].takeIf { frameCount > 0L }
        val next = targets[1 - index]
        glBindFramebuffer(GL_FRAMEBUFFER, next.framebuffer)
        glViewport(0, 0, size.width, size.height)
        glUseProgram(program)
        targets[index].sample()
        glUniform1i(loc("cameraInput"), 0)
        glUniform1i(loc("previousFrame"), 5)
        glUniformMatrix4fv(loc("transform"), 1, false, shader.transform, 0)
        glUniform2f(loc("crop"), 1f, 1f)
        glUniform1i(loc("firstFrame"), if (frameCount == 0L) 1 else 0)
        glUniform1f(loc("addScale"), if (mode == LightPaintBlendMode.ADDITIVE) MonitoringMath.ADD_SCALE else 0f)
        glDrawArrays(GL_TRIANGLES, 0, 3)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        shader.bind()
        val error = glGetError()
        check(error == GL_NO_ERROR) { "Light paint accumulation GL error $error" }
        report(++frameCount)
        return next
    }

    fun read(): Bitmap {
        check(frameCount > 0L) { "No accumulated frames" }
        pause()
        val rgba = ByteBuffer.allocateDirect(size.width * size.height * 4)
        glBindFramebuffer(GL_FRAMEBUFFER, targets[index].framebuffer)
        glReadPixels(0, 0, size.width, size.height, GL_RGBA, GL_UNSIGNED_BYTE, rgba)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        val error = glGetError()
        check(error == GL_NO_ERROR) { "Light paint readback GL error $error" }
        Log.i(VERIFY, "Light paint GPU readback size=$size frames=$frameCount")
        return Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888).apply {
            copyPixelsFromBuffer(rgba)
        }
    }
}
