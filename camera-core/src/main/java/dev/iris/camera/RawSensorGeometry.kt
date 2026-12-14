package dev.iris.camera

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics

internal object RawSensorGeometry {
    fun select(chars: CameraCharacteristics): Dimensions? {
        val streams = chars[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP] ?: return null
        val sizes = streams.getOutputSizes(ImageFormat.RAW_SENSOR).orEmpty().map { Dimensions(it.width, it.height) }
        val pixel = chars[CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE]?.let { Dimensions(it.width, it.height) }
        val active = chars[CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE]
            ?.let { Dimensions(it.width(), it.height()) }
        return select(sizes, pixel, active)
    }

    /** A cropped stream can be advertised yet incompatible with DngCreator. */
    internal fun select(sizes: List<Dimensions>, pixel: Dimensions?, active: Dimensions?): Dimensions? =
        sizes.filter { it.width > 0 && it.height > 0 && (it == pixel || it == active) }.maxByOrNull { it.area }
}
