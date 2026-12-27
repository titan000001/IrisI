package dev.iris.render

/**
 * Cross-lens color & exposure continuity bridge for seamless mid-recording switching:
 * - Optional device-supplied static per-lens RGB trim (defaults to identity for universal support).
 * - Dynamic rolling 3-frame average linear RGB tracking; on a physical lens switch, computes
 *   deltaRgb = clamp(prevAvg / currAvg, 0.72, 1.38) and decays smoothly to (1, 1, 1) over ~10 frames.
 */
class CrossLensColorBridge(
    private val staticTrims: Map<String, FloatArray> = emptyMap(),
) {
    private val avgRgb = floatArrayOf(0.5f, 0.5f, 0.5f)
    private var hasAvg = false
    private val preCutRgb = floatArrayOf(0.5f, 0.5f, 0.5f)
    private var awaitingFirstNewSample = false

    val cutMatchGain = floatArrayOf(1f, 1f, 1f)
    val effectiveGain = floatArrayOf(1f, 1f, 1f)

    @Volatile
    var currentGainScalar = 1.0f
        private set

    fun staticTrimFor(lensId: String, out: FloatArray) {
        val trim = staticTrims[lensId]
        if (trim != null && trim.size >= 3) {
            out[0] = trim[0]; out[1] = trim[1]; out[2] = trim[2]
        } else {
            out[0] = 1.0f; out[1] = 1.0f; out[2] = 1.0f
        }
    }

    fun onPhysicalLensSwitch() {
        if (hasAvg) {
            preCutRgb[0] = avgRgb[0]
            preCutRgb[1] = avgRgb[1]
            preCutRgb[2] = avgRgb[2]
            awaitingFirstNewSample = true
        }
        cutMatchGain[0] = 1.0f; cutMatchGain[1] = 1.0f; cutMatchGain[2] = 1.0f
    }

    fun onMeterRgbSample(r: Float, g: Float, b: Float) {
        if (awaitingFirstNewSample && r > 0.02f && g > 0.02f && b > 0.02f) {
            awaitingFirstNewSample = false
            cutMatchGain[0] = (preCutRgb[0] / r).coerceIn(0.72f, 1.38f)
            cutMatchGain[1] = (preCutRgb[1] / g).coerceIn(0.72f, 1.38f)
            cutMatchGain[2] = (preCutRgb[2] / b).coerceIn(0.72f, 1.38f)
        }
        if (!hasAvg) {
            avgRgb[0] = r; avgRgb[1] = g; avgRgb[2] = b
            hasAvg = true
        } else {
            val a = 0.35f
            avgRgb[0] += (r - avgRgb[0]) * a
            avgRgb[1] += (g - avgRgb[1]) * a
            avgRgb[2] += (b - avgRgb[2]) * a
        }
    }

    fun stepFrame(lensId: String): FloatArray {
        val decay = 0.24f
        cutMatchGain[0] += (1f - cutMatchGain[0]) * decay
        cutMatchGain[1] += (1f - cutMatchGain[1]) * decay
        cutMatchGain[2] += (1f - cutMatchGain[2]) * decay

        val trim = staticTrims[lensId]
        val tr = if (trim != null && trim.size >= 3) trim[0] else 1.0f
        val tg = if (trim != null && trim.size >= 3) trim[1] else 1.0f
        val tb = if (trim != null && trim.size >= 3) trim[2] else 1.0f
        effectiveGain[0] = tr * cutMatchGain[0]
        effectiveGain[1] = tg * cutMatchGain[1]
        effectiveGain[2] = tb * cutMatchGain[2]
        currentGainScalar = (effectiveGain[0] + effectiveGain[1] + effectiveGain[2]) / 3f
        return effectiveGain
    }
}
