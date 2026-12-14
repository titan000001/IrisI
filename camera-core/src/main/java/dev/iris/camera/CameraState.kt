package dev.iris.camera

import android.view.Surface

sealed interface CameraIntent {
    data object Start : CameraIntent
    data object Stop : CameraIntent
    data class SwitchLens(val lensKey: String) : CameraIntent
    data class AttachPreview(val surface: Surface, val size: Dimensions, val token: Long) : CameraIntent
    data class DetachPreview(val token: Long) : CameraIntent

    sealed interface Capture : CameraIntent
    data object CaptureStill : Capture
    data object StartBurst : Capture
    data object StopBurst : Capture
    data class SetCaptureMode(val mode: CaptureMode) : Capture
    data class SetBurstLimit(val limit: Int?) : Capture {
        init { require(limit in BurstOptions.limits) }
    }
    data class SetBurstBracketEvStep(val evStep: Float) : Capture {
        init { require(evStep in BurstOptions.evSteps) }
    }

    sealed interface Control : CameraIntent
    data class SetIso(val iso: Int?) : Control
    data class SetShutter(val exposureTimeNs: Long?) : Control
    data class SetFocus(val focusDistance: Float?) : Control
    data class SetWhiteBalance(val whiteBalance: WhiteBalance?) : Control
    data class SetEv(val steps: Int) : Control
    /** Omit either flag to leave that lock unchanged. */
    data class SetLocks(val aeLocked: Boolean? = null, val afLocked: Boolean? = null) : Control
    data class TapToFocus(val point: MeteringPoint) : Control
}

data class WhiteBalance(val kelvin: Int, val tint: Int = 0) {
    companion object {
        val KELVIN = 2000..10000
        val TINT = -100..100
    }
}

/** Normalized coordinates in the aspect-fit view, with clockwise display rotation in degrees. */
data class MeteringPoint(val x: Float, val y: Float, val viewSize: Dimensions, val displayRotation: Int)

/** A null ISO, time, focus distance or white balance requests Auto for that control.
 * When only one exposure parameter is manual the other is seeded from a measured frame. */
data class ManualControls(
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val focusDistance: Float? = null,
    val whiteBalance: WhiteBalance? = null,
    val evSteps: Int = 0,
    val aeLocked: Boolean = false,
    val afLocked: Boolean = false,
    val meteringPoint: MeteringPoint? = null,
) {
    val manualExposure get() = iso != null || exposureTimeNs != null
}

data class RggbGains(val red: Float, val greenEven: Float, val greenOdd: Float, val blue: Float)

/** Only observed metadata. Null means the result did not report this key. */
data class CaptureTelemetry(
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val focusDistance: Float? = null,
    val afState: String? = null,
    val awbMode: String? = null,
    val gains: RggbGains? = null,
    val evSteps: Int? = null,
    val aeLocked: Boolean? = null,
    val afLocked: Boolean? = null,
    val aeMode: String? = null,
    val afMode: String? = null,
)

data class PreviewSpec(val size: Dimensions, val sensorOrientation: Int?, val facing: Facing)

data class CameraTelemetry(
    val openedId: String,
    val activePhysicalId: String?,
    val focalLengthMm: Float?,
    val zoomRatio: Float?,
    val activeArray: Dimensions?,
    val outputPhysicalId: String? = null,
    val capture: CaptureTelemetry = CaptureTelemetry(),
)

enum class CameraPhase { STOPPED, DISCOVERING, WAITING_FOR_SURFACE, OPENING, STREAMING, ERROR }

enum class CaptureMode { RAW_DNG, CLEAN_JPEG, RAW_BURST }

object BurstOptions {
    val limits = listOf(null, 3, 5, 10, 20)
    val evSteps = listOf(0f, 1f, 2f)

    /** Requested offsets from the base exposure. Longer limits repeat complete five-shot groups. */
    fun sequence(limit: Int?, step: Float): List<Float> {
        if (step == 0f) return emptyList()
        val group = if (limit == null || limit == 3) listOf(0f, -step, step)
            else listOf(0f, -2 * step, -step, step, 2 * step)
        return List(limit ?: group.size) { group[it % group.size] }
    }
}

data class LongExposureProgress(val active: Boolean = false, val targetDurationNs: Long = 0L)

/** Saved metadata comes from the timestamp-matched result and output image, never the preview. */
data class CaptureStatus(
    val mode: CaptureMode = CaptureMode.RAW_DNG,
    val availableModes: Set<CaptureMode> = emptySet(),
    val inFlight: Boolean = false,
    val bursting: Boolean = false,
    val burstFrameCount: Int = 0,
    val burstLimit: Int? = null,
    val burstBracketEvStep: Float = 0f,
    val longExposureProgress: LongExposureProgress = LongExposureProgress(),
    val lastSavedPath: String? = null,
    val exposureTimeNs: Long? = null,
    val iso: Int? = null,
    val dimensions: Dimensions? = null,
    val activePhysicalId: String? = null,
    val error: String? = null,
) {
    val burstBracketSequence: List<Float> get() = BurstOptions.sequence(burstLimit, burstBracketEvStep)
}

data class CameraState(
    val phase: CameraPhase = CameraPhase.STOPPED,
    val map: LensCapabilityMap = LensCapabilityMap(),
    val selectedKey: String? = null,
    val preview: PreviewSpec? = null,
    val telemetry: CameraTelemetry? = null,
    val message: String? = null,
    val controls: ManualControls = ManualControls(),
    val activeLens: LensCapabilities? = null,
    val capture: CaptureStatus = CaptureStatus(),
) {
    val detents get() = activeLens?.detents ?: ManualDetents.EMPTY
    val burstLimit get() = capture.burstLimit
    val burstBracketEvStep get() = capture.burstBracketEvStep
    val burstBracketSequence get() = capture.burstBracketSequence
    val longExposureProgress get() = capture.longExposureProgress
}
