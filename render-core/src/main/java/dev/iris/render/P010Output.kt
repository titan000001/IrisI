package dev.iris.render

import android.content.res.AssetManager
import android.opengl.GLES30.*
import android.util.Log
import dev.iris.camera.ColorProfile
import dev.iris.camera.P010Sink
import dev.iris.camera.VideoOption
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** For encoders that accept P010 but lack a recordable 10-bit window config. */
internal class P010Output(assets: AssetManager, option: VideoOption, private val sink: P010Sink) {
    private val width = option.size.width
    private val height = option.size.height
    private val packWidth = width / 2
    private val packHeight = height + height / 2
    private val transfer = ByteBuffer.allocateDirect(width * height * 3).order(ByteOrder.LITTLE_ENDIAN)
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

    fun submit(shader: GradeProgram, bake: Boolean, compare: Boolean, timestamp: Long): Boolean {
        glBindFramebuffer(GL_FRAMEBUFFER, targets[0])
        shader.draw(true, bake, compare)
        glBindFramebuffer(GL_FRAMEBUFFER, targets[1])
        glUseProgram(pack)
        glViewport(0, 0, packWidth, packHeight)
        glDrawArrays(GL_TRIANGLES, 0, 3)
        transfer.clear()
        glReadPixels(0, 0, packWidth, packHeight, GL_RGBA, GL_UNSIGNED_BYTE, transfer)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        shader.bind()
        val error = glGetError()
        check(error == GL_NO_ERROR) { "P010 pack GL error $error" }
        if (!logged) {
            val center = width * height + width
            val y = transfer.getShort(center).toInt().ushr(6) and 1023
            Log.i(VERIFY, "P010 packed bytes=" + transfer.capacity() + " centerY10=$y timestampNs=$timestamp")
            logged = true
        }
        return sink.submit(transfer, timestamp)
    }
}
