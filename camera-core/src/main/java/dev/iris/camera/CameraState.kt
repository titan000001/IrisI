package dev.iris.camera

import android.view.Surface

sealed interface CameraIntent {
    data object Start : CameraIntent
    data object Stop : CameraIntent
    data class SwitchLens(val lensKey: String) : CameraIntent
    data class AttachPreview(val surface: Surface, val size: Dimensions, val token: Long) : CameraIntent
    data class DetachPreview(val token: Long) : CameraIntent
}

data class PreviewSpec(val size: Dimensions, val sensorOrientation: Int?, val facing: Facing)

data class CameraTelemetry(
    val openedId: String,
    val activePhysicalId: String?,
    val focalLengthMm: Float?,
    val zoomRatio: Float?,
    val activeArray: Dimensions?,
    val outputPhysicalId: String? = null,
)

enum class CameraPhase { STOPPED, DISCOVERING, WAITING_FOR_SURFACE, OPENING, STREAMING, ERROR }

data class CameraState(
    val phase: CameraPhase = CameraPhase.STOPPED,
    val map: LensCapabilityMap = LensCapabilityMap(),
    val selectedKey: String? = null,
    val preview: PreviewSpec? = null,
    val telemetry: CameraTelemetry? = null,
    val message: String? = null,
)
