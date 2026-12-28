package dev.iris.render

import dev.iris.camera.ColorProfile
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** CPU references for the three active profiles in RawLens VfVideoGrade. Matrices are row-major. */
internal object VfVideoGrade {
    val bt2020 = floatArrayOf(
        .6274040f, .3292820f, .0433136f,
        .0690970f, .9195400f, .0113612f,
        .0163916f, .0880132f, .8955950f,
    )
    val cine = floatArrayOf(
        .64567948f, .25911455f, .09520598f,
        .08752999f, .75969956f, .15277045f,
        .03695742f, .12928090f, .83376168f,
    )
    val identity = FloatArray(9) { if (it % 4 == 0) 1f else 0f }

    fun gamut(profile: ColorProfile) = when (profile) {
        ColorProfile.LOG -> cine
        ColorProfile.HLG_10BIT -> bt2020
        ColorProfile.REC_709 -> identity
    }

    /** RGB8 references for the offscreen probe, independent of the camera scene and LUT. */
    fun referencePatches(profile: ColorProfile): List<Int> {
        val m = gamut(profile)
        return listOf(List(3) { 0.0 }, List(3) { .18 }, List(3) { .9 }, listOf(.7, .2, .04)).flatMap { patch ->
            List(3) { channel ->
                val linear = patch.indices.sumOf { m[channel * 3 + it] * patch[it] }
                val encoded = when (profile) {
                    ColorProfile.LOG -> sonySlog3(linear)
                    ColorProfile.HLG_10BIT -> hlgOetf(linear)
                    ColorProfile.REC_709 -> bt709Oetf(linear)
                }
                (encoded * 255).roundToInt()
            }
        }
    }

    fun sonySlog3(x: Double): Double = if (x < .01125) (95 + x * (171.2102946929 - 95) / .01125) / 1023
        else (420 + 261.5 * log10((x + .01) / .19)) / 1023

    fun bt709Oetf(x: Double): Double = x.coerceIn(0.0, 1.0).let {
        if (it < .018) 4.5 * it else 1.099 * it.pow(.45) - .099
    }

    fun hlgOetf(x: Double): Double = x.coerceIn(0.0, 1.0).let {
        if (it <= 1.0 / 12) sqrt(3 * it) else .17883277 * ln(12 * it - .28466892) + .55991073
    }
}
