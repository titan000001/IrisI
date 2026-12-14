package dev.iris.camera

import kotlinx.coroutines.channels.Channel

internal class CreativeSession(
    val settings: CreativeStatus,
    val update: ((CreativeStatus) -> CreativeStatus) -> Unit,
) {
    val commands = Channel<CameraIntent.Creative>(Channel.UNLIMITED)
}

internal val CameraMode.isCreative get() = this == CameraMode.LIGHT_PAINT || this == CameraMode.TIMELAPSE

internal fun LensCapabilities.supports(mode: CameraMode) = when (mode) {
    CameraMode.PHOTO -> true
    CameraMode.VIDEO -> video.options.isNotEmpty()
    CameraMode.TIMELAPSE -> timelapseOptions.isNotEmpty()
    CameraMode.LIGHT_PAINT -> lightPaintSizes.isNotEmpty()
}

internal fun VideoOption.matches(settings: CreativeStatus) = fps == settings.timelapseOutputFps &&
    (profile == ColorProfile.LOG) == (settings.timelapseProfile == TimelapseProfile.LOG_10BIT)

internal fun CreativeStatus.admit(option: VideoOption?) = if (option == null) this else copy(
    timelapseOutputFps = option.fps,
    timelapseBitrate = timelapseBitrate.coerceIn(option.bitrateRange),
    timelapseProfile = if (option.profile == ColorProfile.LOG) TimelapseProfile.LOG_10BIT else TimelapseProfile.REC_709,
)

internal fun CreativeStatus.configure(intent: CameraIntent.Creative, lens: LensCapabilities?): CreativeStatus {
    if (busy) return this
    return when (intent) {
        is CameraIntent.SetTimelapseInterval -> if (intent.ms in CreativeStatus.intervals)
            copy(timelapseIntervalMs = intent.ms) else this
        is CameraIntent.SetTimelapseFps -> if (intent.fps in CreativeStatus.rates)
            copy(timelapseOutputFps = intent.fps) else this
        is CameraIntent.SetTimelapseProfile -> copy(timelapseProfile = intent.profile)
        is CameraIntent.SetTimelapseBitrate -> lens?.timelapseOptions?.firstOrNull {
            it.matches(this)
        }?.let { copy(timelapseBitrate = intent.bps.coerceIn(it.bitrateRange)) } ?: this
        is CameraIntent.SetLightPaintBlend -> copy(lightPaintBlendMode = intent.blend)
        else -> this
    }
}
