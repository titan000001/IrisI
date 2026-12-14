package dev.iris.camera

import kotlin.math.abs

/** Compare the fraction of field lost to aspect fitting. Allow small differences
 * between the active array and aligned stream sizes, never synthesize a size. */
object VideoCrop {
    /** Keep fractional sensor edges. The demosaicer reads absolute Bayer parity. */
    class Center internal constructor(val input: Dimensions, val output: Dimensions) {
        init { require(minOf(input.width, input.height, output.width, output.height) > 0) }
        private val scale = minOf(input.width.toDouble() / output.width, input.height.toDouble() / output.height)
        val uvX = (output.width * scale / input.width).toFloat()
        val uvY = (output.height * scale / input.height).toFloat()
        val width = input.width * uvX
        val height = input.height * uvY
        val left = (input.width - width) / 2f
        val top = (input.height - height) / 2f

        /** Camera producers can rotate the texture into display orientation. Restore the
         * sensor axes before fitting the crop. Keep the OES vertical flip and any inset.
         * Preview rotation and MP4 rotation are both applied downstream, exactly once. */
        fun composeCamera(matrix: FloatArray): Boolean {
            val swapped = abs(matrix[1]) > abs(matrix[0])
            val x = if (swapped) 4 else 0
            val y = if (swapped) 0 else 4
            val reverseX = matrix[x] < 0f
            val reverseY = matrix[y + 1] > 0f
            for (row in 0..3) {
                val dx = matrix[x + row]
                val dy = matrix[y + row]
                if (reverseX) matrix[12 + row] += dx
                if (reverseY) matrix[12 + row] += dy
                matrix[row] = if (reverseX) -dx else dx
                matrix[row + 4] = if (reverseY) -dy else dy
            }
            compose(matrix)
            return swapped
        }

        /** Column-major producer transform times centered UV crop, including producer flips. */
        fun compose(matrix: FloatArray) {
            for (row in 0..3) {
                matrix[12 + row] += matrix[row] * ((1 - uvX) / 2) + matrix[4 + row] * ((1 - uvY) / 2)
                matrix[row] *= uvX
                matrix[4 + row] *= uvY
            }
        }

        override fun toString() = "input=$input rect=[$left,$top,${left+width},${top+height}] " +
            "uv=($uvX,$uvY) output=$output density=(${width/output.width},${height/output.height})"
    }

    fun center(input: Dimensions, output: Dimensions) = Center(input, output)

    private fun fits(size: Dimensions, aspect: Double) =
        size.width > 0 && size.height > 0 && abs(size.aspect - aspect) <= aspect * 0.01

    fun native(size: Dimensions, sensor: Dimensions?) =
        sensor != null && sensor.width > 0 && sensor.height > 0 && fits(size, sensor.aspect)

    fun wide(size: Dimensions) = fits(size, 16.0 / 9.0)
}
