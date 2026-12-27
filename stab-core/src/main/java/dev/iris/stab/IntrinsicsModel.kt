package dev.iris.stab

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics as C
import android.util.Log
import android.util.Size

/**
 * Dynamic per-lens pinhole camera intrinsics normalized to [0..1] UV space.
 * Derives optical zoom baselines from discovered physical focal lengths and sensor dimensions
 * rather than hardcoded camera IDs.
 */
data class LensIntrinsics(
    val lensId: String,
    val fxPx: Float,
    val fyPx: Float,
    val cxPx: Float,
    val cyPx: Float,
    val activeArray: Rect,
    val opticalBaseZoom: Float = 1.0f,
)

class IntrinsicsModel {
    companion object {
        private const val TAG = "CAM_VERIFY"
    }

    private val cache = mutableMapOf<String, LensIntrinsics>()

    @Volatile
    var lastFxNorm = 0.72f
        private set

    @Volatile
    var lastFyNorm = 1.28f
        private set

    /**
     * Registers a physical or standalone camera with an optional optical baseline zoom
     * discovered from the logical multi-camera's focal-length ratio.
     */
    fun registerLens(lensId: String, chars: C, opticalBaseZoom: Float = 1.0f) {
        val active = chars[C.SENSOR_INFO_ACTIVE_ARRAY_SIZE] ?: Rect(0, 0, 4080, 3072)
        val cal = chars[C.LENS_INTRINSIC_CALIBRATION]
        val fx: Float
        val fy: Float
        val cx: Float
        val cy: Float
        if (cal != null && cal.size >= 4 && cal[0] > 50f && cal[1] > 50f) {
            fx = cal[0]; fy = cal[1]; cx = cal[2]; cy = cal[3]
        } else {
            val fl = chars[C.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]?.firstOrNull() ?: 4.0f
            val phys = chars[C.SENSOR_INFO_PHYSICAL_SIZE]
            val pw = phys?.width ?: 6.0f
            val ph = phys?.height ?: 4.5f
            fx = fl * active.width() / pw
            fy = fl * active.height() / ph
            cx = active.width() * 0.5f
            cy = active.height() * 0.5f
        }
        val base = opticalBaseZoom.coerceAtLeast(0.1f)
        cache[lensId] = LensIntrinsics(lensId, fx, fy, cx, cy, active, base)
        Log.i(
            TAG,
            "INTRINSICS_REG | lens=$lensId fx=${"%.1f".format(fx)} fy=${"%.1f".format(fy)} " +
                "cx=${"%.1f".format(cx)} cy=${"%.1f".format(cy)} arr=${active.width()}x${active.height()} base=${"%.2f".format(base)}",
        )
    }

    /**
     * Registers a precomputed [LensIntrinsics] entry (useful for unit tests and custom discovery).
     */
    fun register(intrinsics: LensIntrinsics) {
        cache[intrinsics.lensId] = intrinsics
    }

    fun computeNormalized(
        lensId: String,
        cropRegion: Rect?,
        zoomRatio: Float,
        frameSize: Size,
        out4: FloatArray,
    ) {
        val intr = cache[lensId] ?: cache.values.firstOrNull()
        if (intr == null) {
            out4[0] = 0.72f; out4[1] = 1.28f; out4[2] = 0.5f; out4[3] = 0.5f
            return
        }
        val cropW = (cropRegion?.width()?.toFloat() ?: intr.activeArray.width().toFloat()).coerceAtLeast(1f)
        val cropH = (cropRegion?.height()?.toFloat() ?: intr.activeArray.height().toFloat()).coerceAtLeast(1f)
        val frameAspect = frameSize.width.toFloat() / frameSize.height.coerceAtLeast(1)
        val cropAspect = cropW / cropH
        val effW: Float
        val effH: Float
        if (frameAspect > cropAspect) {
            effW = cropW
            effH = cropW / frameAspect
        } else {
            effH = cropH
            effW = cropH * frameAspect
        }
        val relZoom = (zoomRatio.coerceAtLeast(0.1f) / intr.opticalBaseZoom).coerceAtLeast(1.0f)
        val halAlreadyCropped = (intr.activeArray.width() / cropW) > 1.25f
        val extraZoom = if (halAlreadyCropped) 1.0f else relZoom

        val fxN = (intr.fxPx * extraZoom / effW).coerceIn(0.20f, 8.0f)
        val fyN = (intr.fyPx * extraZoom / effH).coerceIn(0.20f, 8.0f)
        val cxOff = ((intr.cxPx - (cropRegion?.left ?: 0) - (cropW - effW) * 0.5f) / effW).coerceIn(0.35f, 0.65f)
        val cyOff = ((intr.cyPx - (cropRegion?.top ?: 0) - (cropH - effH) * 0.5f) / effH).coerceIn(0.35f, 0.65f)

        out4[0] = fxN; out4[1] = fyN; out4[2] = cxOff; out4[3] = cyOff
        lastFxNorm = fxN; lastFyNorm = fyN
    }
}
