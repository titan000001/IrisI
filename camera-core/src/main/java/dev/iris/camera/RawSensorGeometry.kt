package dev.iris.camera

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult

internal object RawSensorGeometry {
    fun canDecode(c: CameraCharacteristics): Boolean {
        val results = c.availableCaptureResultKeys
        return c[CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT] in setOf(
                CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB, CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG,
                CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG, CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR) &&
            CaptureResult.COLOR_CORRECTION_GAINS in results && CaptureResult.COLOR_CORRECTION_TRANSFORM in results &&
            c[CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL] != null && c[CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN] != null
    }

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
