package dev.iris.render

import android.content.res.AssetManager
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES30.*
import android.util.Log
import dev.iris.camera.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

internal fun linkProgram(assets: AssetManager, fragment: String, raw: Boolean = false): Int {
    val program = glCreateProgram()
    val status = IntArray(1)
    fun attach(type: Int, file: String) {
        val shader = glCreateShader(type)
        val src = assets.open(file).bufferedReader().use { it.readText() }
        glShaderSource(shader, if (raw) src.replace("#version 300 es", "#version 300 es\n#define BAYER") else src)
        glCompileShader(shader)
        glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0)
        check(status[0] != 0) { "$file " + glGetShaderInfoLog(shader) }
        glAttachShader(program, shader)
        glDeleteShader(shader)
    }
    attach(GL_VERTEX_SHADER, "iris.vert")
    attach(GL_FRAGMENT_SHADER, fragment)
    glLinkProgram(program)
    glGetProgramiv(program, GL_LINK_STATUS, status, 0)
    check(status[0] != 0) { glGetProgramInfoLog(program) }
    return program
}

/** All GL names belong to the session's private context and die with it. */
internal class GradeProgram(private val plan: RenderPlan, assets: AssetManager) {
    private val program = linkProgram(assets, "iris.frag", plan.option?.pipeline == VideoPipelineMode.RAW_ISP)
    fun bind() = glUseProgram(program)
    var input = plan.option?.inputSize ?: plan.lightPaintSize ?: plan.preview.size
        private set
    private val output = plan.option?.size ?: input
    private var crop = VideoCrop.center(input, output)
    private var firstTransform = true
    private val locations = mutableMapOf<String, Int>()
    private fun loc(name: String) = locations.getOrPut(name) { glGetUniformLocation(program, name) }
    private val textures = IntArray(3)
    val transform = FloatArray(16)
    private var front = plan.preview.facing == Facing.FRONT
    private var sensor = plan.preview.sensorOrientation ?: 0
    private val angle get() = sensor + if (front) plan.rotationDegrees else -plan.rotationDegrees
    private var encodeTransform = RecordingTransform(0, false, false)
    val previewTurns get() = ((angle + 360) % 360) / 90
    private val raw = plan.option?.pipeline == VideoPipelineMode.RAW_ISP
    private var active: LutAsset? = null
    private val unity = floatArrayOf(1f,1f,1f,1f)
    private var staging = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    private fun floats(values: FloatArray): ByteBuffer {
        val bytes = 4 * values.size
        if (staging.capacity() < bytes) staging = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        staging.clear()
        staging.asFloatBuffer().put(values)
        return staging
    }

    init {
        glUseProgram(program)
        glDisable(GL_DITHER)
        glGenTextures(textures.size, textures, 0)
        fun sampler(unit: Int, target: Int, name: String, filter: Int = GL_LINEAR) {
            glUniform1i(loc(name), unit)
            glActiveTexture(GL_TEXTURE0 + unit)
            glBindTexture(target, textures[unit])
            glTexParameteri(target, GL_TEXTURE_MIN_FILTER, filter)
            glTexParameteri(target, GL_TEXTURE_MAG_FILTER, filter)
            glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            if (target == GL_TEXTURE_3D) glTexParameteri(target, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)
        }
        sampler(2, GL_TEXTURE_3D, "lut")
        glTexImage3D(GL_TEXTURE_3D, 0, GL_RGB16F, 1, 1, 1, 0, GL_RGB, GL_FLOAT, floats(unity))
        if (raw) {
            sampler(1, GL_TEXTURE_2D, "shading")
            sampler(0, GL_TEXTURE_2D, "rawInput", GL_NEAREST)
            glTexStorage2D(GL_TEXTURE_2D, 1, GL_R16UI, input.width, input.height)
        } else {
            sampler(0, GL_TEXTURE_EXTERNAL_OES, "cameraInput")
            glUniform1i(loc("hlgInput"), if (plan.option?.hlgInput == true) 1 else 0)
        }
        health("setup")
        Log.i(VERIFY, "Framing pipeline=${plan.option?.pipeline} $crop holder=${plan.preview.size}")
    }

    private fun health(op: String) {
        val code = glGetError()
        check(code == GL_NO_ERROR) { "$op GL error 0x" + code.toString(16) }
    }

    fun changeInput(option: VideoOption, facing: Facing, device: Int, track: Int) {
        bind()
        front = facing == Facing.FRONT
        sensor = requireNotNull(option.route.sensorOrientation)
        encodeTransform = RecordingTransform.relative(sensor, front, device, track)
        if (raw && input != option.inputSize) {
            glActiveTexture(GL_TEXTURE0)
            glDeleteTextures(1, textures, 0)
            glGenTextures(1, textures, 0)
            glBindTexture(GL_TEXTURE_2D, textures[0])
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
            glTexStorage2D(GL_TEXTURE_2D, 1, GL_R16UI, option.inputSize.width, option.inputSize.height)
        }
        input = option.inputSize
        val swapped = encodeTransform.turns % 2 != 0
        crop = VideoCrop.center(input, if (swapped) Dimensions(output.height, output.width) else output)
        firstTransform = true
        health("switch")
        Log.i(VERIFY, "GPU input facing=$facing sensor=$sensor device=$device track=$track $encodeTransform $crop")
    }

    fun cameraTexture() = SurfaceTexture(textures[0]).apply { setDefaultBufferSize(input.width, input.height) }

    fun upload(texture: SurfaceTexture) {
        glActiveTexture(GL_TEXTURE0)
        texture.updateTexImage()
        texture.getTransformMatrix(transform)
        if (firstTransform) Log.i(VERIFY, "SurfaceTexture producer=" + transform.contentToString())
        crop.composeCamera(transform)
        if (firstTransform) {
            Log.i(VERIFY, "SurfaceTexture x crop=" + transform.contentToString())
            firstTransform = false
        }
        glUniformMatrix4fv(loc("transform"), 1, false, transform, 0)
    }

    private fun matrix(name: String, rows: FloatArray) {
        val columns = FloatArray(9) { rows[it / 3 + (it % 3) * 3] }
        glUniformMatrix3fv(loc(name), 1, false, columns, 0)
    }

    fun upload(frame: BayerFrame) {
        glActiveTexture(GL_TEXTURE0)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 2)
        glPixelStorei(GL_UNPACK_ROW_LENGTH, frame.rowStrideBytes / 2)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, input.width, input.height, GL_RED_INTEGER, GL_UNSIGNED_SHORT, frame.plane)
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
        glActiveTexture(GL_TEXTURE1)
        val dims = frame.shadingSize
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, dims?.width ?: 1, dims?.height ?: 1, 0,
            GL_RGBA, GL_FLOAT, floats(frame.shading ?: unity))
        glUniform4fv(loc("black"), 1, frame.black, 0)
        glUniform4fv(loc("gains"), 1, frame.gains, 0)
        glUniform1f(loc("white"), frame.white)
        val red = frame.cfa.name.indexOf('R')
        glUniform2i(loc("redSite"), red % 2, red / 2)
        matrix("cameraToLinear", frame.matrix)
    }

    fun select(asset: LutAsset?, load: (LutAsset) -> CubeLut) {
        if (active == asset) return
        if (asset != null) {
            val cube = load(asset)
            val n = cube.size
            glActiveTexture(GL_TEXTURE2)
            glTexImage3D(GL_TEXTURE_3D, 0, GL_RGB16F, n, n, n, 0, GL_RGB, GL_FLOAT, floats(cube.rgb))
            glUniform3fv(loc("domainMin"), 1, cube.min, 0)
            glUniform3fv(loc("domainMax"), 1, cube.max, 0)
            health("bind LUT")
            Log.i(VERIFY, "3D LUT bound id=" + asset.id + " size=$n filter=trilinear")
        }
        active = asset
    }

    fun draw(encode: Boolean, bake: Boolean, compare: Boolean = false) {
        val size = if (encode) output else plan.preview.size
        val profile = if (encode) requireNotNull(plan.option).profile else ColorProfile.REC_709
        glUniform1i(loc("turns"), if (encode) encodeTransform.turns else previewTurns)
        glUniform1i(loc("mirror"), if (if (encode) encodeTransform.mirrorX else front) 1 else 0)
        glUniform1i(loc("mirrorY"), if (encode && encodeTransform.mirrorY) 1 else 0)
        // OES already has the crop in its texture matrix.
        glUniform2f(loc("crop"), if (raw) crop.uvX else 1f, if (raw) crop.uvY else 1f)
        matrix("gamut", VfVideoGrade.gamut(profile))
        glUniform1i(loc("transfer"), when (profile) {
            ColorProfile.REC_709 -> 0
            ColorProfile.LOG -> 1
            ColorProfile.HLG_10BIT -> 2
        })
        if (compare && bake) compareLut()
        glViewport(0, 0, size.width, size.height)
        glUniform1i(loc("useLut"), if (bake) 1 else 0)
        glDrawArrays(GL_TRIANGLES, 0, 3)
        health("draw encoder=$encode")
    }

    // Render a small sample grid twice to the same target before the first full encoder draw.
    private fun compareLut() {
        val n = minOf(32, output.width, output.height)
        fun sample(enabled: Int): ByteBuffer {
            glViewport(0, 0, n, n)
            glUniform1i(loc("useLut"), enabled)
            glDrawArrays(GL_TRIANGLES, 0, 3)
            val pixels = ByteBuffer.allocateDirect(n * n * 4)
            glReadPixels(0, 0, n, n, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
            health("LUT comparison")
            return pixels
        }
        val plain = sample(0)
        val baked = sample(1)
        val delta = (0 until plain.capacity()).sumOf { abs((plain[it].toInt() and 255) - (baked[it].toInt() and 255)) }
        Log.i(VERIFY, "LUT same-frame encoder input samples=" + n*n + " meanAbsDelta8=" + delta / (3.0*n*n))
    }
}
