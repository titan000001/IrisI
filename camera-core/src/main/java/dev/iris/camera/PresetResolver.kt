package dev.iris.camera

import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only user choices cross a process boundary. Measurements and metering points belong to a stream. */
internal fun CameraState.snapshotPreset(name: String, rememberedVideo: VideoSettings? = null): CameraPreset {
    require(phase == CameraPhase.STREAMING && !busy) { "Wait for the camera to be ready" }
    val lens = requireNotNull(activeLens) { "Lens unavailable" }
    return CameraPreset(
        id = UUID.randomUUID().toString(), name = name.trim(), mode = mode,
        preferredLensRole = map.optics.role(lens), captureMode = capture.mode,
        burstLimit = burstLimit, burstBracketEvStep = burstBracketEvStep,
        manual3A = controls.copy(meteringPoint = null), evStepSize = lens.aeCompensationStep,
        activeLutId = activeLut?.id, lutBakeIn = lutBakeIn, crispness = looks.crispness,
        monitoring = monitoring, timelapseIntervalMs = creative.timelapseIntervalMs,
        timelapseProfile = creative.timelapseProfile, timelapseOutputFps = creative.timelapseOutputFps,
        timelapseBitrate = creative.timelapseBitrate, lightPaintBlendMode = creative.lightPaintBlendMode,
    ).withVideo(video.settings ?: rememberedVideo ?: lens.video.resolve(null))
}

private fun CameraPreset.withVideo(settings: VideoSettings?): CameraPreset {
    val option = settings?.option ?: return this
    return copy(videoPipeline = option.pipeline, videoProfile = option.profile, openGate = option.openGate,
        videoSize = option.size, targetFps = option.fps, videoBitrateBps = settings.bitrate,
        audioSettings = settings.audio)
}

/** Resolve the whole rig before asking the engine to replace the current camera owner. */
internal class PresetResolver(private val state: CameraState, private val log: (String) -> Unit) {
    private val map = state.map

    fun starters(): List<CameraPreset> {
        val ranked = map.optics.ranked(LensRole())
        val video = CameraPreset("starter:open-gate", "RAW Open Gate Log", true, CameraMode.VIDEO,
            videoPipeline = VideoPipelineMode.RAW_ISP, videoProfile = ColorProfile.LOG,
            openGate = true, videoBitrateBps = 100_000_000)
        val burst = CameraPreset("starter:burst", "RAW Burst AEB", true, captureMode = CaptureMode.RAW_BURST,
            burstLimit = 3, burstBracketEvStep = 2f)
        val paint = CameraPreset("starter:paint", "Light Painting", true, CameraMode.LIGHT_PAINT,
            lightPaintBlendMode = LightPaintBlendMode.LIGHTEN)
        // CreativeRecorder requests AE + AWB lock together after metering and validates both results.
        // Do not offer a starter whose defining feature is absent on every route.
        return buildList {
            fun addFirst(rig: CameraPreset, allowed: (LensCapabilities) -> Boolean) {
                val lens = ranked.firstOrNull(allowed)
                if (lens == null) {
                    log("Preset unavailable id=${rig.id} no supported route")
                    return
                }
                add(resolve(rig.copy(preferredLensRole = map.optics.role(lens))).preset)
            }
            addFirst(video) { lens -> state.gpuAvailable && lens.video.options.any {
                it.openGate && it.profile == ColorProfile.LOG && it.main10
            } && lens.video.resolve(null) != null }
            addFirst(burst) { lens -> lens.rawSensorSupported && lens.routes.first().sensorOrientation != null &&
                BurstCoordinator.supported(burst.manual3A, lens.forRoute(lens.routes.first(), map)) }
            addFirst(paint) { state.gpuAvailable && it.supports(CameraMode.LIGHT_PAINT) }
        }
    }

    fun resolve(saved: CameraPreset): ResolvedPreset {
        val ranked = map.optics.ranked(saved.preferredLensRole)
        val selected = ranked.firstOrNull { lens ->
            when (saved.mode) {
                CameraMode.PHOTO -> lens.canSavePhoto()
                CameraMode.VIDEO -> state.gpuAvailable && lens.video.settingsFor(saved) != null
                else -> state.gpuAvailable && lens.supports(saved.mode)
            }
        }
        val lens = requireNotNull(selected ?: ranked.firstOrNull { it.canSavePhoto() }) { "No compatible lens" }
        val mode = if (selected != null) saved.mode else CameraMode.PHOTO
        val video = if (state.gpuAvailable) lens.video.settingsFor(saved) else null
        // Preserve dormant creative choices until a timelapse actually needs an encoder.
        val lapse = if (mode != CameraMode.TIMELAPSE) null else lens.timelapseOptions.minWithOrNull(compareBy<VideoOption> {
            (it.profile == ColorProfile.LOG) != (saved.timelapseProfile == TimelapseProfile.LOG_10BIT)
        }.thenBy { abs(it.fps.toLong() - saved.timelapseOutputFps) })
        val route = when (mode) {
            CameraMode.PHOTO -> lens.routes.first()
            CameraMode.VIDEO -> requireNotNull(video).option.route
            CameraMode.TIMELAPSE -> requireNotNull(lapse).route
            CameraMode.LIGHT_PAINT -> lens.lightPaintSizes.keys.first()
        }
        val routed = lens.forRoute(route, map)
        val controls = saved.clampedControls(routed, video?.option?.fps.takeIf { mode == CameraMode.VIDEO })
        val capture = when {
            !lens.rawSensorSupported -> CaptureMode.CLEAN_JPEG
            !lens.jpegSupported && saved.captureMode == CaptureMode.CLEAN_JPEG -> CaptureMode.RAW_DNG
            else -> saved.captureMode
        }
        val step = saved.burstBracketEvStep.takeIf {
            lens.rawSensorSupported && it in BurstOptions.evSteps && BurstCoordinator.supported(controls, routed)
        } ?: 0f
        val lut = state.luts.firstOrNull { it.id == saved.activeLutId && state.gpuAvailable }
        val looks = LookSettings(lut, saved.lutBakeIn && lut != null, saved.crispness && state.gpuAvailable)
        val monitor = saved.monitoring.run {
            copy(showHistogram = showHistogram && state.gpuAvailable, showZebras = showZebras && state.gpuAvailable,
                showFocusPeaking = showFocusPeaking && state.gpuAvailable, zebraThresholdIre = zebraThresholdIre.coerceIn(70, 100))
        }
        val creative = CreativeStatus(timelapseProfile = saved.timelapseProfile,
            timelapseOutputFps = saved.timelapseOutputFps, timelapseBitrate = saved.timelapseBitrate).admit(lapse)
        val target = saved.withVideo(video).copy(mode = mode, preferredLensRole = map.optics.role(lens),
            captureMode = capture, burstLimit = saved.burstLimit.takeIf { it in BurstOptions.limits },
            burstBracketEvStep = step, manual3A = controls, evStepSize = routed.aeCompensationStep,
            activeLutId = lut?.id, lutBakeIn = looks.lutBakeIn, crispness = looks.crispness, monitoring = monitor,
            timelapseIntervalMs = CreativeStatus.intervals.minBy { abs(it.toDouble() - saved.timelapseIntervalMs) },
            timelapseProfile = creative.timelapseProfile, timelapseOutputFps = creative.timelapseOutputFps,
            timelapseBitrate = creative.timelapseBitrate)
        if (saved != target) log("Preset adapted id=${saved.id} key=${lens.key} requested=$saved admitted=$target")
        return ResolvedPreset(target, lens.key, video, looks)
    }

    private fun LensCapabilities.canSavePhoto() = (jpegSupported || rawSensorSupported) &&
        routes.any { it.sensorOrientation != null }

    private fun CameraPreset.clampedControls(lens: LensCapabilities, fps: Int?): ManualControls {
        val previous = evStepSize
        val step = lens.aeCompensationStep
        val evSteps = if (previous != null && previous.isFinite() && previous > 0f && step != null && step > 0f)
            (manual3A.evSteps * previous.toDouble() / step).roundToInt() else manual3A.evSteps
        val limits = if (fps == null) lens else lens.copy(manual = lens.manual.copy(
            exposureTimeRangeNs = lens.exposureTimeRangeNs?.let { range ->
                (range.first..minOf(range.last, 1_000_000_000L / fps)).takeUnless { it.isEmpty() }
            }))
        return Manual3AMath.clamp(manual3A.copy(evSteps = evSteps, meteringPoint = null), limits)
    }

    private fun VideoCapabilities.settingsFor(saved: CameraPreset): VideoSettings? {
        // Prefer a supported gate/profile pair over losing either when RAW ISP is unavailable.
        val option = options.minWithOrNull(compareBy<VideoOption> { it.profile != saved.videoProfile }
            .thenBy { it.openGate != saved.openGate }.thenBy { it.pipeline != saved.videoPipeline }
            .thenBy { saved.videoSize != null && it.size != saved.videoSize }
            .thenBy { abs(it.fps.toLong() - saved.targetFps) }.thenByDescending { it.size.area }) ?: return null
        // Reuse the same audio/device and bitrate admission as interactive camera settings.
        return copy(options = listOf(option)).resolve(VideoSettings(option, saved.videoBitrateBps, saved.audioSettings))
    }
}
