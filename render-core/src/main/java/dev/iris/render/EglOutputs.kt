package dev.iris.render

import android.opengl.*
import android.opengl.EGL14.*
import android.util.Log
import android.view.Surface
import dev.iris.camera.RenderPlan

/** One ES3 context, two window surfaces. Refuse RGBA8 conversion on a Main10 plan. */
internal class EglOutputs : AutoCloseable {
    private val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
    private var context = EGL_NO_CONTEXT
    private var view = EGL_NO_SURFACE
    private var video = EGL_NO_SURFACE
    var bits = 0
        private set

    private fun requireEgl(ok: Boolean, op: String) {
        check(ok) { "$op EGL 0x" + eglGetError().toString(16) }
    }

    fun init(plan: RenderPlan) {
        requireEgl(eglInitialize(display, null, 0, null, 0), "initialize")
        val depth = if (plan.option?.main10 == true && plan.p010 == null) 10 else 8
        val configs = arrayOfNulls<EGLConfig>(64)
        val count = IntArray(1)
        val attrs = intArrayOf(EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT, EGL_RED_SIZE, depth, EGL_GREEN_SIZE, depth,
            EGL_BLUE_SIZE, depth, EGL_ALPHA_SIZE, if (depth == 10) 2 else 0,
            EGLExt.EGL_RECORDABLE_ANDROID, if (plan.encoder != null) EGL_TRUE else -1, EGL_NONE)
        requireEgl(eglChooseConfig(display, attrs, 0, configs, 0, configs.size, count, 0), "choose config")
        val value = IntArray(1)
        val config = configs.filterNotNull().firstOrNull { c ->
            listOf(EGL_RED_SIZE, EGL_GREEN_SIZE, EGL_BLUE_SIZE).all {
                eglGetConfigAttrib(display, c, it, value, 0) && value[0] == depth
            }
        } ?: error("No compatible EGL RGB$depth config for encoder=" + (plan.encoder != null))
        context = eglCreateContext(display, config, EGL_NO_CONTEXT,
            intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
        requireEgl(context != EGL_NO_CONTEXT, "create ES3 context")
        fun window(surface: Surface): EGLSurface = eglCreateWindowSurface(display, config, surface,
            intArrayOf(EGL_NONE), 0).also { requireEgl(it != EGL_NO_SURFACE, "create RGB$depth window") }
        view = window(plan.display)
        video = plan.encoder?.let(::window) ?: EGL_NO_SURFACE
        bind(plan.encoder != null)
        val channels = listOf(GLES30.GL_RED_BITS, GLES30.GL_GREEN_BITS, GLES30.GL_BLUE_BITS, GLES30.GL_ALPHA_BITS)
            .map { GLES30.glGetIntegerv(it, value, 0); value[0] }
        bits = channels.take(3).min()
        Log.i(VERIFY, "EGL encoder=" + (plan.encoder != null) + " rgbaBits=$channels renderer=" +
            GLES30.glGetString(GLES30.GL_RENDERER))
        check(bits == depth) { "EGL requested RGB$depth, got $channels" }
        bind(false)
    }

    fun bind(encode: Boolean) {
        val target = if (encode) video else view
        requireEgl(eglMakeCurrent(display, target, target, context), "bind encoder=$encode")
    }

    fun swap(timestamp: Long? = null) {
        if (timestamp != null) requireEgl(EGLExt.eglPresentationTimeANDROID(display, video, timestamp), "timestamp")
        requireEgl(eglSwapBuffers(display, if (timestamp == null) view else video), "swap")
    }

    override fun close() {
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
        if (video != EGL_NO_SURFACE) eglDestroySurface(display, video)
        if (view != EGL_NO_SURFACE) eglDestroySurface(display, view)
        if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context)
        eglReleaseThread()
        eglTerminate(display)
    }
}
