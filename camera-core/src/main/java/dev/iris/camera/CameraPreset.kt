package dev.iris.camera

/** Relative angle of view and facing travel across devices. A camera key is only a hint. */
data class LensRole(
    val facing: Facing = Facing.BACK,
    val opticalRatio: Float = 1f,
    val physicalKey: String? = null,
)

/** The selected physical key may be one of several routes represented by an optical pill. */
data class LensPill(val key: String, val label: String, val selected: Boolean, val unavailable: String? = null)

/** JSON snapshot of user choices. No live metering point, surface or recording state. */
data class CameraPreset(
    val id: String,
    val name: String,
    val isStarter: Boolean = false,
    val mode: CameraMode = CameraMode.PHOTO,
    val preferredLensRole: LensRole = LensRole(),
    val captureMode: CaptureMode = CaptureMode.RAW_DNG,
    val videoPipeline: VideoPipelineMode = VideoPipelineMode.CLEAN_GPU,
    val videoProfile: ColorProfile = ColorProfile.REC_709,
    val openGate: Boolean = false,
    val videoSize: Dimensions? = null,
    val targetFps: Int = 30,
    val videoBitrateBps: Int = 50_000_000,
    val audioSettings: AudioSettings = AudioSettings(),
    val burstLimit: Int? = null,
    val burstBracketEvStep: Float = 0f,
    val manual3A: ManualControls = ManualControls(),
    val evStepSize: Float? = null,
    val activeLutId: String? = null,
    val lutBakeIn: Boolean = false,
    val crispness: Boolean = false,
    val monitoring: MonitoringSettings = MonitoringSettings(),
    val timelapseIntervalMs: Long = 1_000,
    val timelapseProfile: TimelapseProfile = TimelapseProfile.LOG_10BIT,
    val timelapseOutputFps: Int = 24,
    val timelapseBitrate: Int = 50_000_000,
    val lightPaintBlendMode: LightPaintBlendMode = LightPaintBlendMode.LIGHTEN,
) {
    companion object { const val MAX_NAME_LENGTH = 48 }
}

/** One validated target. The engine installs it only after the previous camera owner closes. */
internal data class ResolvedPreset(
    val preset: CameraPreset,
    val lensKey: String,
    val video: VideoSettings?,
    val looks: LookSettings,
)

internal data class PresetLibrary(
    val presets: List<CameraPreset> = emptyList(),
    val error: String? = null,
    val busy: Boolean = false,
)
