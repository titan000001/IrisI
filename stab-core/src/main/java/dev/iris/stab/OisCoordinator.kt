package dev.iris.stab

import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult

/**
 * Hardware OIS + HAL EIS cooperation policy.
 * Disables vendor EIS whenever gyro stabilization is active so frames remain uncropped.
 */
object OisCoordinator {
    fun shouldEnableHardwareOis(stabMode: StabMode, lensSupportsOis: Boolean): Boolean {
        if (!lensSupportsOis) return false
        return when (stabMode) {
            StabMode.OFF, StabMode.STANDARD -> true
            StabMode.ACTION, StabMode.HORIZON -> false
        }
    }

    fun applyRequestKeys(
        builder: CaptureRequest.Builder,
        stabMode: StabMode,
        lensSupportsOis: Boolean,
        lensSupportsOisData: Boolean,
    ): Boolean {
        val oisOn = shouldEnableHardwareOis(stabMode, lensSupportsOis)
        if (stabMode != StabMode.OFF) {
            builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
            )
        }
        builder.set(
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
            if (oisOn) CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
            else CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF,
        )
        if (lensSupportsOisData) {
            builder.set(
                CaptureRequest.STATISTICS_OIS_DATA_MODE,
                if (oisOn) CaptureRequest.STATISTICS_OIS_DATA_MODE_ON
                else CaptureRequest.STATISTICS_OIS_DATA_MODE_OFF,
            )
        }
        return oisOn
    }

    fun readOisSampleCount(result: TotalCaptureResult): Int =
        result[CaptureResult.STATISTICS_OIS_SAMPLES]?.size ?: 0
}
