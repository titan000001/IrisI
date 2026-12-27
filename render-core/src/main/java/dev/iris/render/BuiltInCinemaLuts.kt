package dev.iris.render

import dev.iris.camera.LutAsset
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Procedural 33x33x33 cinema LUTs ported from EyeCam so Log monitoring and filmic looks
 * work out of the box without bundling large binary assets.
 */
internal object BuiltInCinemaLuts {
    const val APPLE_LOG_TO_709 = "builtin:apple-log-709"
    const val FILM_WARM = "builtin:film-warm"
    const val CINEMA_SUBTLE = "builtin:cinema-subtle"

    val assets: List<LutAsset> = listOf(
        LutAsset("asset:$APPLE_LOG_TO_709", "Apple Log → 709", APPLE_LOG_TO_709),
        LutAsset("asset:$FILM_WARM", "Film Warm", FILM_WARM),
        LutAsset("asset:$CINEMA_SUBTLE", "Cinema Subtle", CINEMA_SUBTLE),
    )

    fun load(path: String): CubeLut? = when (path) {
        APPLE_LOG_TO_709 -> createAppleLogToRec709()
        FILM_WARM -> createFilmWarm()
        CINEMA_SUBTLE -> createCinemaSubtle()
        else -> null
    }

    private fun identityCube(n: Int, transform: (Float, Float, Float) -> Triple<Float, Float, Float>): CubeLut {
        val data = FloatArray(n * n * n * 3)
        var idx = 0
        for (bi in 0 until n) {
            for (gi in 0 until n) {
                for (ri in 0 until n) {
                    val (r, g, b) = transform(ri.toFloat() / (n - 1), gi.toFloat() / (n - 1), bi.toFloat() / (n - 1))
                    data[idx++] = r.coerceIn(0f, 1f)
                    data[idx++] = g.coerceIn(0f, 1f)
                    data[idx++] = b.coerceIn(0f, 1f)
                }
            }
        }
        return CubeLut(n, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), data)
    }

    private fun createAppleLogToRec709(n: Int = 33): CubeLut {
        val r0 = -0.05641088
        val rt = 0.01
        val c = 47.28711236
        val beta = 0.00964052
        val gamma = 0.08550479
        val delta = 0.69336945
        val pt = c * (rt - r0) * (rt - r0)

        fun invAppleLog(p: Double): Double = when {
            p <= 0.0 -> 0.0
            p < pt -> (sqrt(p / c) + r0).coerceAtLeast(0.0)
            else -> (2.0.pow((p - delta) / gamma) - beta).coerceAtLeast(0.0)
        }

        fun filmic(x: Double): Double {
            val v = (x * 0.34).coerceAtLeast(0.0)
            return ((v * (2.51 * v + 0.03)) / (v * (2.43 * v + 0.59) + 0.14)).coerceIn(0.0, 1.0)
        }

        fun linearTo709(l: Double): Float {
            val v = l.coerceIn(0.0, 1.0)
            return (if (v < 0.018) 4.5 * v else 1.099 * v.pow(0.45) - 0.099).toFloat().coerceIn(0f, 1f)
        }

        return identityCube(n) { r, g, b ->
            val rl = invAppleLog(r.toDouble())
            val gl = invAppleLog(g.toDouble())
            val bl = invAppleLog(b.toDouble())
            Triple(
                linearTo709(filmic(1.18 * rl - 0.14 * gl - 0.04 * bl)),
                linearTo709(filmic(-0.05 * rl + 1.09 * gl - 0.04 * bl)),
                linearTo709(filmic(-0.01 * rl - 0.08 * gl + 1.09 * bl)),
            )
        }
    }

    private fun createFilmWarm(n: Int = 33): CubeLut = identityCube(n) { ri, gi, bi ->
        val r = 0.018f + 0.96f * (ri * ri * (3f - 2f * ri) * 0.35f + ri * 0.65f)
        val g = 0.016f + 0.95f * (gi * gi * (3f - 2f * gi) * 0.35f + gi * 0.65f)
        val b = 0.012f + 0.92f * (bi * bi * (3f - 2f * bi) * 0.35f + bi * 0.65f)
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        Triple(r + 0.03f * luma, g + 0.01f * luma, b - 0.035f * luma)
    }

    private fun createCinemaSubtle(n: Int = 33): CubeLut = identityCube(n) { r, g, b ->
        val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val shadow = (1f - l).coerceIn(0f, 1f)
        val hi = l.coerceIn(0f, 1f)
        Triple(
            r - 0.025f * shadow + 0.03f * hi,
            g + 0.006f * shadow + 0.008f * hi,
            b + 0.032f * shadow - 0.03f * hi,
        )
    }
}
