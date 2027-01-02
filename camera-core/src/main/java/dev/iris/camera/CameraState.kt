package dev.iris.camera

import android.view.Surface

sealed interface CameraIntent {
    data class SaveSettings(val value: AppSettings) : CameraIntent
    data object Start : CameraIntent
    data object Stop : CameraIntent
    data object CancelSelfTimer : CameraIntent
    data class SwitchLens(val lensKey: String, val initialZoom: Float? = null) : CameraIntent
    data class SetShowAllPhysicalLenses(val show: Boolean) : CameraIntent
    data class SetTelemetryExpanded(val expanded: Boolean) : CameraIntent

    sealed interface Preset : CameraIntent
    data class SaveCurrentAsPreset(val name: String) : Preset
    data class ApplyPreset(val id: String) : Preset
    data class RenamePreset(val id: String, val newName: String) : Preset
    data class DeletePreset(val id: String) : Preset

    sealed interface Gallery : CameraIntent
    data object RefreshLatestMedia : Gallery
    data class DeleteMedia(val uri: android.net.Uri) : Gallery
    data class ShareMedia(val uri: android.net.Uri) : Gallery
    data class OpenMedia(val uri: android.net.Uri) : Gallery
    data class AttachPreview(val surface: Surface, val size: Dimensions, val token: Long) : CameraIntent
    data class DetachPreview(val token: Long) : CameraIntent

    sealed interface Monitoring : CameraIntent
    data class SetHistogram(val enabled: Boolean) : Monitoring
    data class SetZebras(val enabled: Boolean) : Monitoring
    data class SetZebraThreshold(val ire: Int) : Monitoring
    data class SetFocusPeaking(val enabled: Boolean) : Monitoring
    data class SetPeakingColor(val color: PeakingColor) : Monitoring
    data class SetPeakingSensitivity(val sensitivity: PeakingSensitivity) : Monitoring
    data class SetScopeMode(val mode: ScopeMode) : Monitoring
    data class SetFalseColor(val enabled: Boolean) : Monitoring
    data class SetLeveler(val enabled: Boolean) : Monitoring
    data class SetFrameGuide(val guide: FrameGuide) : Monitoring
    data class DeviceLevel(val level: DeviceLevelState?) : Monitoring

    sealed interface Creative : CameraIntent
    data class SetTimelapseInterval(val ms: Long) : Creative
    data class SetTimelapseFps(val fps: Int) : Creative
    data class SetTimelapseProfile(val profile: TimelapseProfile) : Creative
    data class SetTimelapseBitrate(val bps: Int) : Creative
    data object StartTimelapse : Creative
    data object StopTimelapse : Creative
    data class SetLightPaintBlend(val blend: LightPaintBlendMode) : Creative
    data object StartLightPaint : Creative
    data object PauseLightPaint : Creative
    data object StopAndSaveLightPaint : Creative
    data object ResetLightPaint : Creative

    sealed interface Video : CameraIntent
    /** Centered video crop on the selected optical lens. Never reconfigures the encoder. */
    data class SetVideoZoom(val factor: Float) : Video
    data class SetLensSelectionLocked(val locked: Boolean) : Video
    data class SetPipeline(val pipeline: VideoPipelineMode) : Video
    data class SetCodec(val codec: VideoCodec) : Video
    sealed interface Look : CameraIntent
    data class SelectLut(val lut: LutAsset?) : Look
    data class RemoveLut(val lut: LutAsset) : Look
    data object PickLut : Look
    data object PickLuts : Look
    data class ImportLut(val uri: android.net.Uri) : Look
    data class ImportLuts(val uris: List<android.net.Uri>) : Look
    data class SetLutBakeIn(val bake: Boolean) : Look
    data class SetCrispness(val enabled: Boolean) : Look
    data class SetMode(val mode: CameraMode) : Video
    data class SetVideoSize(val size: Dimensions) : Video
    data class SetFrameRate(val fps: Int) : Video
    data class SetProfile(val profile: ColorProfile) : Video
    data class SetVideoBitrate(val bps: Int) : Video
    data class SetMicSource(val source: MicSource) : Video
    data class SetAudioDevice(val deviceId: Int?) : Video
    data class SetSampleRate(val hz: Int) : Video
    data class SetAudioBitrate(val bps: Int) : Video
    data object StartRecording : Video
    data object StopRecording : Video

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
    data class SetTorch(val enabled: Boolean) : Control
    data class TapToFocus(val point: MeteringPoint) : Control
}

data class WhiteBalance(val kelvin: Int, val tint: Int = 0) {
    companion object {
        val KELVIN = 2000..10000
        val TINT = -100..100
    }
}

/** Normalized coordinates in the aspect-fit view, with clockwise display rotation in degrees. */
data class MeteringPoint(val x: Float, val y: Float, val viewSize: Dimensions, val displayRotation: Int,
                         val videoZoom: Float = 1f)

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
    val torchEnabled: Boolean = false,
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

data class PreviewSpec(val size: Dimensions, val sensorOrientation: Int?, val facing: Facing,
                       val outputSize: Dimensions? = null) {
    val framing get() = outputSize ?: size
}

enum class PhotoPreviewSource { SENSOR_RAW, DEVICE }

data class CameraTelemetry(
    val openedId: String,
    val activePhysicalId: String?,
    val focalLengthMm: Float?,
    val zoomRatio: Float?,
    val activeArray: Dimensions?,
    val outputPhysicalId: String? = null,
    val capture: CaptureTelemetry = CaptureTelemetry(),
    val photoPreview: PhotoPreviewSource? = null,
)

enum class CameraPhase { STOPPED, DISCOVERING, WAITING_FOR_SURFACE, OPENING, STREAMING, ERROR }

enum class CameraMode { PHOTO, VIDEO, TIMELAPSE, LIGHT_PAINT }
enum class FrameGuide { NONE, GRID_3X3, GRID_GOLDEN, GRID_DIAGONAL, CROSSHAIR, RATIO_2_39, RATIO_2_35, RATIO_1_85, RATIO_16_9, RATIO_9_16, RATIO_4_3, RATIO_1_1 }
enum class PeakingColor(val label: String) { CYAN("Cyan"), GREEN("Green"), RED("Red"), YELLOW("Yellow") }
enum class PeakingSensitivity(val label: String, val thresholdSquared: Float) {
    LOW("Low", 0.50f),
    MEDIUM("Medium", 0.25f),
    HIGH("High", 0.12f),
}
enum class VideoStabilizationMode(val label: String) { OFF("Off"), OIS("Optical (OIS)"), EIS("Electronic (EIS)") }
enum class ScopeMode(val label: String) { HISTOGRAM("Histogram"), WAVEFORM("Waveform"), PARADE("RGB Parade") }
enum class VideoCodec(val label: String, val mime: String) {
    HEVC("HEVC", "video/hevc"),
    H264("H.264", "video/avc"),
    AV1("AV1", "video/av01"),
}
enum class PinnedShortcut(val label: String) {
    NONE("None"),
    GRID("Grid"),
    PEAKING("Peaking"),
    ZEBRAS("Zebras"),
    FALSE_COLOR("False color"),
    LEVEL("Level"),
}
enum class TimelapseProfile { LOG_10BIT, REC_709 }
enum class LightPaintBlendMode { LIGHTEN, ADDITIVE }
enum class CreativePhase { IDLE, LOCKING, ACTIVE, PAUSED, SAVING }

data class HistogramData(
    val luma: List<Float>,
    val red: List<Float>,
    val green: List<Float>,
    val blue: List<Float>,
    val scopeColumns: Int = 0,
    val scopeRows: Int = 0,
    val waveform: List<Float> = emptyList(),
    val paradeR: List<Float> = emptyList(),
    val paradeG: List<Float> = emptyList(),
    val paradeB: List<Float> = emptyList(),
)
data class DeviceLevelState(val rollDegrees: Float, val pitchDegrees: Float, val isLevel: Boolean)
data class MonitoringSettings(
    val showHistogram: Boolean = false,
    val showZebras: Boolean = false,
    val zebraThresholdIre: Int = 95,
    val showFocusPeaking: Boolean = false,
    val showLeveler: Boolean = false,
    val frameGuide: FrameGuide = FrameGuide.NONE,
    val peakingColor: PeakingColor = PeakingColor.CYAN,
    val peakingSensitivity: PeakingSensitivity = PeakingSensitivity.MEDIUM,
    val scopeMode: ScopeMode = ScopeMode.HISTOGRAM,
    val showFalseColor: Boolean = false,
)

data class CreativeStatus(
    val timelapseIntervalMs: Long = 1000L,
    val timelapseOutputFps: Int = 24,
    val timelapseProfile: TimelapseProfile = TimelapseProfile.LOG_10BIT,
    val timelapseBitrate: Int = 50_000_000,
    val lightPaintBlendMode: LightPaintBlendMode = LightPaintBlendMode.LIGHTEN,
    val phase: CreativePhase = CreativePhase.IDLE,
    val frames: Long = 0,
    val elapsedMs: Long = 0,
    val lastSavedPath: String? = null,
    val error: String? = null,
) {
    val busy get() = phase != CreativePhase.IDLE
    companion object {
        val intervals = listOf(1000L, 2000L, 5000L, 10000L, 30000L)
        val rates = listOf(24, 30)
    }
}

enum class VideoPipelineMode { RAW_ISP, CLEAN_GPU }
enum class ColorProfile { REC_709, HLG_10BIT, LOG }
enum class MicSource { CAMCORDER, MIC, UNPROCESSED }
enum class RecordingPhase { IDLE, RECORDING, STOPPING }

/** One exact camera/encoder combination. Rates are in frames or bits per second. */
data class VideoOption(
    val size: Dimensions,
    val openGate: Boolean,
    val fps: Int,
    val profile: ColorProfile,
    val encoderName: String,
    val mime: String,
    val bitrateRange: IntRange,
    val route: LensRoute,
    val aeRange: IntRange = fps..fps,
    val hlgPreview: Boolean = false,
    val logPoints: Int = 0,
    val previewSizes: List<Dimensions> = route.sizes,
    val pipeline: VideoPipelineMode = VideoPipelineMode.CLEAN_GPU,
    val inputSize: Dimensions = size,
    val halfSize: Boolean = false,
    val main10: Boolean = profile == ColorProfile.HLG_10BIT,
    val hlgInput: Boolean = false,
) {
    val codec: VideoCodec get() = VideoCodec.entries.firstOrNull { it.mime == mime } ?: VideoCodec.HEVC
    val bitratePresets get() = listOf(20, 35, 50, 75, 100, 125, 150, 200, 250, 300)
        .map { (it * 1_000_000).coerceIn(bitrateRange) }.distinct()
}

data class AudioInput(val id: Int, val name: String, val sampleRates: List<Int>)
data class AudioCapabilities(
    val inputs: List<AudioInput> = emptyList(),
    val sources: List<MicSource> = emptyList(),
    val sampleRates: List<Int> = emptyList(),
    val bitrates: List<Int> = emptyList(),
) {
    fun ratesFor(deviceId: Int?) = inputs.find { it.id == deviceId }?.sampleRates ?: sampleRates

    /** Port IDs can change between connections. Never guess between similarly named inputs. */
    fun preferredInput(saved: String?): AudioInput? {
        if (saved.isNullOrBlank()) return null
        val eligible = inputs.filter { it.sampleRates.isNotEmpty() }
        return eligible.singleOrNull { it.name == saved } ?: eligible.singleOrNull {
            it.name.substringBeforeLast(" #") == saved.substringBeforeLast(" #")
        }
    }
}

data class VideoCapabilities(
    val options: List<VideoOption> = emptyList(),
    val profileConstraints: Map<Long, Set<Long>> = emptyMap(),
    val tonemapMaxPoints: Int = 0,
    val audio: AudioCapabilities = AudioCapabilities(),
)

data class AudioSettings(
    val source: MicSource = MicSource.CAMCORDER,
    val deviceId: Int? = null,
    val sampleRate: Int = 48_000,
    val bitrate: Int = 192_000,
)

data class VideoSettings(val option: VideoOption, val bitrate: Int, val audio: AudioSettings)
data class AudioLevel(val peakDbfs: Float, val rmsDbfs: Float)

/** Populated only from codec output formats or measured samples. */
data class EncoderTelemetry(
    val size: Dimensions,
    val mime: String,
    val bitrate: Int?,
    val profile: ColorProfile?,
    val bitDepth: Int? = null,
    val colorStandard: Int? = null,
    val colorTransfer: Int? = null,
    val audioMime: String? = null,
    val sampleRate: Int? = null,
    val channels: Int? = null,
    val audioBitrate: Int? = null,
    /** Measured MP4 track end difference, positive when sound ends later. */
    val audioEndDeltaUs: Long? = null,
) {
    val audioTimingWarning get() = audioEndDeltaUs?.let { kotlin.math.abs(it) > 250_000L } == true
}

data class VideoStatus(
    val settings: VideoSettings? = null,
    val phase: RecordingPhase = RecordingPhase.IDLE,
    val elapsedMs: Long = 0,
    val levels: List<AudioLevel> = emptyList(),
    val actual: EncoderTelemetry? = null,
    val logAccepted: Boolean? = null,
    val gpu: GpuTelemetry? = null,
    val switchingTo: String? = null,
    val lastSavedPath: String? = null,
    val error: String? = null,
    val zoomTarget: Float = 1f,
    /** Prevent accidental lens-strip switches. Digital zoom and manual controls stay live. */
    val lensSelectionLocked: Boolean = false,
    /** Latest PowerManager thermal status during active video (API 29+), null when idle/unsupported. */
    val thermalStatus: Int? = null,
)

enum class CaptureMode { RAW_DNG, CLEAN_JPEG, RAW_BURST }

/** Try both readers first, then honor the user's format on single-reader devices. */
internal fun LensCapabilities.stillStreamPlans(preferred: CaptureMode) = buildList {
    if (rawSensorSupported && jpegSupported) add(true to true)
    if (jpegSupported && preferred == CaptureMode.CLEAN_JPEG) add(false to true)
    if (rawSensorSupported) add(true to false)
    if (jpegSupported && preferred != CaptureMode.CLEAN_JPEG) add(false to true)
    add(false to false)
}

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
    val outputSize: Dimensions? = null,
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

/** A delayed shutter is valid only for the same ready lens and still format. */
data class TimedStill(val lensKey: String, val format: CaptureMode) {
    val command get() = if (format == CaptureMode.RAW_BURST) CameraIntent.StartBurst else CameraIntent.CaptureStill

    fun validFor(state: CameraState) = state.mode == CameraMode.PHOTO && state.selectedKey == lensKey &&
        state.capture.mode == format && format in state.capture.availableModes && !state.busy && !state.presetBusy &&
        state.phase == CameraPhase.STREAMING && state.message == null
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
    val mode: CameraMode = CameraMode.PHOTO,
    val video: VideoStatus = VideoStatus(),
    val looks: LookSettings = LookSettings(),
    val luts: List<LutAsset> = emptyList(),
    val lookError: String? = null,
    val gpuAvailable: Boolean = false,
    val monitoring: MonitoringSettings = MonitoringSettings(),
    val histogram: HistogramData? = null,
    val deviceLevel: DeviceLevelState? = null,
    val creative: CreativeStatus = CreativeStatus(),
    val showAllPhysicalLenses: Boolean = false,
    val lensPills: List<LensPill> = emptyList(),
    val presets: List<CameraPreset> = emptyList(),
    val presetBusy: Boolean = false,
    val presetError: String? = null,
    val latestMedia: MediaLibraryItem? = null,
    val galleryError: String? = null,
    val telemetryExpanded: Boolean = false,
    val uiRotationDegrees: Int = 0,
    val batteryPercent: Int? = null,
    val preferences: AppSettings = AppSettings(),
    val settingsError: String? = null,
    val countdownSec: Int? = null,
) {
    val busy get() = capture.inFlight || capture.bursting || creative.busy || video.phase != RecordingPhase.IDLE
    val activeLut get() = looks.activeLut
    val lutBakeIn get() = looks.lutBakeIn
    val detents get() = activeLens?.detents ?: ManualDetents.EMPTY
    val burstLimit get() = capture.burstLimit
    val burstBracketEvStep get() = capture.burstBracketEvStep
    val burstBracketSequence get() = capture.burstBracketSequence
    val longExposureProgress get() = capture.longExposureProgress
}
