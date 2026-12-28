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

internal val VideoOption.timelapseProfile get() =
    if (profile == ColorProfile.LOG) TimelapseProfile.LOG_10BIT else TimelapseProfile.REC_709

internal fun VideoOption.matches(settings: CreativeStatus) = fps == settings.timelapseOutputFps &&
    timelapseProfile == settings.timelapseProfile

internal fun CreativeStatus.admit(option: VideoOption?) = if (option == null) this else copy(
    timelapseOutputFps = option.fps,
    timelapseBitrate = timelapseBitrate.coerceIn(option.bitrateRange),
    timelapseProfile = option.timelapseProfile,
)

internal fun CreativeStatus.configure(intent: CameraIntent.Creative, mode: CameraMode, lens: LensCapabilities?): CreativeStatus {
    if (busy || lens == null) return this
    if (mode == CameraMode.LIGHT_PAINT && intent is CameraIntent.SetLightPaintBlend) {
        return copy(lightPaintBlendMode = intent.blend)
    }
    if (mode != CameraMode.TIMELAPSE) return this
    val options = lens.timelapseOptions
    return when (intent) {
        is CameraIntent.SetTimelapseInterval -> if (intent.ms in CreativeStatus.intervals)
            copy(timelapseIntervalMs = intent.ms) else this
        is CameraIntent.SetTimelapseFps -> admit(options.firstOrNull {
            it.fps == intent.fps && it.timelapseProfile == timelapseProfile
        })
        is CameraIntent.SetTimelapseProfile -> admit(options.filter { it.timelapseProfile == intent.profile }
            .minByOrNull { kotlin.math.abs(it.fps - timelapseOutputFps) })
        is CameraIntent.SetTimelapseBitrate -> options.firstOrNull { it.matches(this) }?.let {
            copy(timelapseBitrate = intent.bps.coerceIn(it.bitrateRange))
        } ?: this
        else -> this
    }
}
