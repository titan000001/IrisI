package dev.iris.camera

import kotlin.math.abs

/** Resolve only advertised combinations. An explicit size always wins over preferences. */
internal fun VideoCapabilities.resolve(
    previous: VideoSettings?,
    intent: CameraIntent.Video? = null,
): VideoSettings? {
    if (options.isEmpty()) return null
    val old = previous?.option
    val size = (intent as? CameraIntent.SetVideoSize)?.size ?: old?.size
    val profile = (intent as? CameraIntent.SetProfile)?.profile ?: old?.profile ?: ColorProfile.REC_709
    val fps = (intent as? CameraIntent.SetFrameRate)?.fps ?: old?.fps ?: 30
    val pipeline = (intent as? CameraIntent.SetPipeline)?.pipeline ?: old?.pipeline ?: VideoPipelineMode.CLEAN_GPU
    val codec = (intent as? CameraIntent.SetCodec)?.codec ?: old?.codec ?: VideoCodec.HEVC
    val option = options.minWith(compareBy<VideoOption> { it.pipeline != pipeline }
        .thenBy { it.codec != codec }
        .thenBy { size != null && it.size != size }
        .thenBy { intent is CameraIntent.SetFrameRate && it.fps != fps }
        .thenBy { it.profile != profile }
        .thenBy { it.profile != ColorProfile.REC_709 }
        .thenBy { abs(it.fps.toLong() - fps) }
        .thenBy { if (old?.openGate == true) !it.openGate else !VideoCrop.wide(it.size) }
        .thenByDescending { it.size.area }
        .thenBy { old != null && it.route != old.route }
        .thenBy { (it.route as? LensRoute.LogicalZoomRatio)?.ratio != 1f })
    val bps = (intent as? CameraIntent.SetVideoBitrate)?.bps ?: previous?.bitrate ?: 50_000_000
    val sound = audio.resolve(previous?.audio ?: AudioSettings(), intent) ?: return null
    return VideoSettings(option, bps.coerceIn(option.bitrateRange), sound)
}

private fun AudioCapabilities.resolve(old: AudioSettings, intent: CameraIntent.Video?): AudioSettings? {
    val requested = when (intent) {
        is CameraIntent.SetMicSource -> old.copy(source = intent.source)
        is CameraIntent.SetAudioDevice -> old.copy(deviceId = intent.deviceId)
        is CameraIntent.SetSampleRate -> old.copy(sampleRate = intent.hz)
        is CameraIntent.SetAudioBitrate -> old.copy(bitrate = intent.bps)
        else -> old
    }
    val id = requested.deviceId?.takeIf { key -> inputs.any { it.id == key && it.sampleRates.isNotEmpty() } }
    val rates = ratesFor(id)
    if (sources.isEmpty() || rates.isEmpty() || bitrates.isEmpty()) return null
    return AudioSettings(
        source = requested.source.takeIf { it in sources } ?: sources.first(),
        deviceId = id,
        sampleRate = rates.minBy { abs(it.toLong() - requested.sampleRate) },
        bitrate = bitrates.minBy { abs(it.toLong() - requested.bitrate) },
    )
}

/** Retry preview sizes and equivalent physical routes, never downgrade a recording target. */
internal fun VideoSettings.previewPlans(capabilities: VideoCapabilities): List<Pair<VideoOption, Dimensions>> {
    val equivalents = capabilities.options.filter {
        it.pipeline == option.pipeline && it.main10 == option.main10 && it.hlgInput == option.hlgInput &&
            it.size == option.size && it.profile == option.profile && it.fps == option.fps &&
            it.openGate == option.openGate && it.mime == option.mime && bitrate in it.bitrateRange
    }.sortedBy { it != option }
    val routes = equivalents.map { candidate ->
        candidate.previewSizes.sortedBy { abs(it.aspect - candidate.size.aspect) > 0.015 }
            .take(3).map { candidate to it }
    }
    return routes.mapNotNull { it.firstOrNull() } + routes.flatMap { it.drop(1) }
}

/** Camera timing is reported in integer nanoseconds. Allow sub-percent sensor clock rounding. */
internal fun supportsCadence(minFrameNs: Long, fps: Int) =
    fps > 0 && minFrameNs >= 0 && minFrameNs <= 1_005_000_000L / fps

/** Clean video needs a genuine HLG camera stream. The RAW route feeds Bayer data to
 * the shader and never requests a dynamic range profile on the RAW_SENSOR reader. */
internal fun allowsHlg(pipeline: VideoPipelineMode, lensHlg: Boolean, cameraHlg: Boolean) =
    lensHlg && (pipeline == VideoPipelineMode.RAW_ISP || cameraHlg)

internal fun Map<Long, Set<Long>>.allowsPair(a: Long, b: Long): Boolean {
    val from = this[a] ?: return false
    val to = this[b] ?: return false
    return (from.isEmpty() || b in from) && (to.isEmpty() || a in to)
}
