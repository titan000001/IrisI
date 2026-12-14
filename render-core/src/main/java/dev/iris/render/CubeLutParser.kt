package dev.iris.render

import java.io.Reader
import kotlin.math.abs
import kotlin.math.roundToInt

/** The red axis varies fastest, matching the x axis of a 3D texture. */
internal class CubeLut(val size: Int, val min: FloatArray, val max: FloatArray, val rgb: FloatArray) {
    private fun position(byte: Int, axis: Int) =
        ((byte / 255f - min[axis]) / (max[axis] - min[axis])).coerceIn(0f, 1f) * (size - 1)

    // Trilinear CPU sampling for JPEG stills, without allocating one array per pixel.
    fun apply(pixel: Int): Int {
        val x = position((pixel ushr 16) and 255, 0)
        val y = position((pixel ushr 8) and 255, 1)
        val z = position(pixel and 255, 2)
        val r = x.toInt().coerceAtMost(size - 2)
        val g = y.toInt().coerceAtMost(size - 2)
        val b = z.toInt().coerceAtMost(size - 2)
        val row = size * 3
        val plane = size * row
        val base = b * plane + g * row + r * 3
        fun line(i: Int) = rgb[i] + (rgb[i + 3] - rgb[i]) * (x - r)
        fun slice(i: Int) = line(i) * (1 - (y - g)) + line(i + row) * (y - g)
        var out = -1
        for (i in base..base + 2) {
            val v = slice(i) * (1 - (z - b)) + slice(i + plane) * (z - b)
            out = (out shl 8) or (v.coerceIn(0f, 1f) * 255).roundToInt()
        }
        return out
    }
}

internal object CubeLutParser {
    private val whitespace = Regex("\\s+")
    private val number = Regex("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")
    private val title = Regex("TITLE\\s+\"[^\"]*\"")

    fun parse(reader: Reader): CubeLut {
        var size = 0
        var data = FloatArray(0)
        var offset = 0
        val lo = FloatArray(3)
        val hi = FloatArray(3) { 1f }
        val headers = mutableSetOf<String>()
        reader.buffered().lineSequence().forEachIndexed { index, raw ->
            val line = raw.removePrefix("\uFEFF").substringBefore('#').trim()
            if (line.isEmpty()) return@forEachIndexed
            val message = "Invalid .cube at line " + (index + 1)
            require(line.length <= 4096) { message }
            val words = line.split(whitespace, limit = 4)
            fun triple(target: FloatArray, start: Int, skip: Int) {
                require(words.size == 3 + skip) { message }
                for (i in 0..2) {
                    val s = words[i + skip]
                    require(s.length <= 64 && number.matches(s)) { message }
                    val n = s.toFloat()
                    require(abs(n) <= 65504f) { message }
                    target[start + i] = n
                }
            }
            val tag = words.first()
            if (tag.first().isLetter()) {
                require(offset == 0 && headers.add(tag)) { message }
                when (tag) {
                    "TITLE" -> require(title.matches(line)) { message }
                    "LUT_3D_SIZE" -> {
                        require(words.size == 2 && words[1] in setOf("17", "33", "65")) {
                            "Expected a 17, 33 or 65 point 3D LUT"
                        }
                        size = words[1].toInt()
                        data = FloatArray(3 * size * size * size)
                    }
                    "DOMAIN_MIN" -> triple(lo, 0, 1)
                    "DOMAIN_MAX" -> triple(hi, 0, 1)
                    else -> throw IllegalArgumentException(message)
                }
            } else {
                require(offset < data.size) { message }
                triple(data, offset, 0)
                offset += 3
            }
        }
        require(size > 0 && offset == data.size) { "Incomplete 3D LUT" }
        require(lo.indices.all { hi[it] - lo[it] >= java.lang.Float.MIN_NORMAL }) { "Invalid LUT domain" }
        return CubeLut(size, lo, hi, data)
    }
}
