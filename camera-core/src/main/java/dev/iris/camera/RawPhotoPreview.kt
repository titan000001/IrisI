package dev.iris.camera

import android.hardware.camera2.CameraCharacteristics as Keys
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.media.Image
import android.os.SystemClock

/** The image handler decodes paired planes. Only a successful display swap confirms RAW. */
internal class RawPhotoPreview(val size: Dimensions, sensor: Keys, device: Keys) {
    private val decoder = BayerDecoder(size, sensor)
    private val shading = CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE in device.availableCaptureRequestKeys &&
        sensor[Keys.STATISTICS_INFO_AVAILABLE_LENS_SHADING_MAP_MODES]
            ?.contains(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE_ON) == true
    lateinit var renderer: RenderSession
    @Volatile private var failure: Exception? = null
    @Volatile private var lastDisplayMs = 0L
    private var waitingSince = 0L

    fun configure(builder: CaptureRequest.Builder) {
        if (shading) builder.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE,
            CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE_ON)
    }

    fun submit(image: Image, result: CaptureResult, release: () -> Unit) {
        if (failure != null) return release()
        try {
            renderer.submitRaw(decoder.frame(image, result, release))
        } catch (error: Exception) {
            failure = error
        }
    }

    fun displayed(stats: GpuTelemetry) {
        if (stats.pipeline == VideoPipelineMode.RAW_ISP && stats.input == size) lastDisplayMs = SystemClock.uptimeMillis()
    }

    fun ready(capturing: Boolean): Boolean {
        val now = SystemClock.uptimeMillis()
        if (waitingSince == 0L || capturing) waitingSince = now
        if (!capturing) {
            failure?.let { throw it }
            renderer.checkHealth()
            check(now - maxOf(waitingSince, lastDisplayMs) < 4_000L) { "No RAW preview frames displayed" }
        }
        return lastDisplayMs != 0L
    }
}
