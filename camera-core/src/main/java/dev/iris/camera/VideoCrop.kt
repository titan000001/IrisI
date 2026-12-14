package dev.iris.camera

import kotlin.math.abs

/** Compare the fraction of field lost to aspect fitting. Allow small differences
 * between the active array and aligned stream sizes, never synthesize a size. */
internal object VideoCrop {
    private fun fits(size: Dimensions, aspect: Double) =
        size.width > 0 && size.height > 0 && abs(size.aspect - aspect) <= aspect * 0.01

    fun native(size: Dimensions, sensor: Dimensions?) =
        sensor != null && sensor.width > 0 && sensor.height > 0 && fits(size, sensor.aspect)

    fun wide(size: Dimensions) = fits(size, 16.0 / 9.0)
}
