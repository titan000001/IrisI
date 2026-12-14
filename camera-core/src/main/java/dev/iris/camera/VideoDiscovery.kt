package dev.iris.camera

import android.hardware.camera2.CameraCharacteristics as Keys
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.util.Log

/** Per discovery pass. Both physical outputs and the opened device constrain a route. */
internal class VideoDiscovery(private val manager: CameraManager, audioManager: AudioManager) {
    private data class Streams(
        val durations: Map<Dimensions, Long>,
        val rates: Set<IntRange>,
        val constraints: Map<Long, Set<Long>>,
        val curvePoints: Int,
    ) {
        fun supports(size: Dimensions, fps: Int) = durations[size]?.let { supportsCadence(it, fps) } == true
    }

    private val audio by lazy { audioManager.discoverAudio() }
    private val cameras = mutableMapOf<String, Streams>()
    private val encoders = mutableMapOf<Triple<Dimensions, Int, ColorProfile>, EncoderChoice?>()

    private fun read(id: String) = cameras.getOrPut(id) {
        val c = manager.getCameraCharacteristics(id)
        val map = requireNotNull(c[Keys.SCALER_STREAM_CONFIGURATION_MAP])
        val durations = map.getOutputSizes(MediaCodec::class.java).orEmpty().associate { s ->
            Dimensions(s.width, s.height) to map.getOutputMinFrameDuration(MediaCodec::class.java, s)
        }
        val profiles = if (Build.VERSION.SDK_INT >= 33) {
            c[Keys.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES]?.let { info ->
                info.supportedProfiles.associateWith { info.getProfileCaptureRequestConstraints(it).toSet() }
            }.orEmpty()
        } else emptyMap()
        val request = c.availableCaptureRequestKeys
        val results = c.availableCaptureResultKeys
        val canLog = c[Keys.TONEMAP_AVAILABLE_TONE_MAP_MODES]?.contains(Keys.TONEMAP_MODE_CONTRAST_CURVE) == true &&
            CaptureRequest.TONEMAP_CURVE in request && CaptureRequest.TONEMAP_MODE in request &&
            CaptureResult.TONEMAP_CURVE in results && CaptureResult.TONEMAP_MODE in results
        val points = if (canLog) c[Keys.TONEMAP_MAX_CURVE_POINTS] ?: 0 else 0
        val rates = if (CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE in request)
            c[Keys.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES].orEmpty().map { it.lower..it.upper }.toSet()
        else emptySet()
        Streams(durations, rates, profiles, points)
    }

    fun forLens(lens: LensCapabilities): VideoCapabilities {
        val child = read(lens.key)
        val options = if (audio.sources.isEmpty() || audio.bitrates.isEmpty() || audio.sampleRates.isEmpty()) {
            emptyList()
        } else lens.routes.flatMap { route ->
            runCatching { combinations(lens, route, child, read(route.cameraId)) }.getOrElse {
                Log.w(VERIFY, "No video route for ${lens.key} via ${route.cameraId}", it)
                emptyList()
            }
        }
        val sizes = EncodedVideoLadder.candidates(options.map { it.size }, lens.activeArray)
        val gate = sizes.firstOrNull { it.openGate }?.size
        val admitted = options.map { it.copy(openGate = it.size == gate) }.sortedByDescending { it.size.area }
        Log.i(VERIFY, "Video capabilities key=${lens.key} profiles=${child.constraints} " +
            "curvePoints=${child.curvePoints} formats=${admitted.map { it.profile }.distinct()} " +
            "rates=${admitted.map { it.fps }.distinct()} gate=$gate " +
            "sizes=${sizes.map { "${it.size.width}x${it.size.height}" }}")
        return VideoCapabilities(admitted, child.constraints, child.curvePoints, audio)
    }

    private fun combinations(lens: LensCapabilities, route: LensRoute, child: Streams, parent: Streams) = buildList {
        val profiles = mutableListOf(ColorProfile.REC_709)
        val points = minOf(child.curvePoints, parent.curvePoints)
        val hlg = DynamicRangeProfiles.HLG10
        val pairs = listOf(child.constraints, parent.constraints)
        val mixed = pairs.all { it.allowsPair(hlg, DynamicRangeProfiles.STANDARD) }
        if (Build.VERSION.SDK_INT >= 33 && (mixed || pairs.all { it.allowsPair(hlg, hlg) })) {
            profiles += ColorProfile.HLG_10BIT
        }
        if (points >= 3) profiles += ColorProfile.LOG
        // Prefer fixed cadence. The upper endpoint is the only selectable target of a variable range.
        val rates = (child.rates intersect parent.rates).filter { it.first > 0 }
            .sortedByDescending { it.first }.distinctBy { it.last }
        val candidates = EncodedVideoLadder.candidates(child.durations.keys.intersect(parent.durations.keys)
            .toList(), lens.activeArray)
        for (range in rates) {
            val fps = range.last
            val previews = route.sizes.filter { parent.supports(it, fps) && child.supports(it, fps) }
            if (previews.isEmpty()) continue
            for ((size) in candidates) {
                if (!parent.supports(size, fps) || !child.supports(size, fps)) continue
                for (profile in profiles) {
                    val key = Triple(size, fps, profile)
                    if (key !in encoders) encoders[key] = EncodedVideoProbe.find(size, fps, profile)
                    val codec = encoders[key] ?: continue
                    add(VideoOption(size, false, fps, profile, codec.name, codec.mime, codec.bitrateRange,
                        route, range, profile == ColorProfile.HLG_10BIT && !mixed, points, previews))
                }
            }
        }
    }
}

private fun AudioManager.discoverAudio(): AudioCapabilities {
    val mime = MediaFormat.MIMETYPE_AUDIO_AAC
    val encoder = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .firstNotNullOfOrNull { info ->
            if (!info.isEncoder || mime !in info.supportedTypes) null
            else runCatching { info.getCapabilitiesForType(mime).audioCapabilities }.getOrNull()
        } ?: return AudioCapabilities()
    val rates = listOf(48_000, 44_100).filter { hz ->
        encoder.isSampleRateSupported(hz) && listOf(AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.CHANNEL_IN_STEREO).any { ch ->
            AudioRecord.getMinBufferSize(hz, ch, AudioFormat.ENCODING_PCM_16BIT) > 0
        }
    }
    val bitrates = listOf(128_000, 192_000, 256_000, 320_000).filter { encoder.bitrateRange.contains(it) }
    val sources = buildList {
        add(MicSource.CAMCORDER)
        add(MicSource.MIC)
        if (getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED).toBoolean()) {
            add(MicSource.UNPROCESSED)
        }
    }
    val devices = getDevices(AudioManager.GET_DEVICES_INPUTS).mapNotNull { input ->
        if (!input.isSource || input.type == AudioDeviceInfo.TYPE_TELEPHONY ||
            input.type == AudioDeviceInfo.TYPE_REMOTE_SUBMIX) return@mapNotNull null
        val supported = rates.filter { input.sampleRates.isEmpty() || it in input.sampleRates }
        if (supported.isEmpty()) return@mapNotNull null
        val name = when (input.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in mic"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
            else -> input.productName.toString()
        }
        AudioInput(input.id, "$name #${input.id}", supported)
    }
    Log.i(VERIFY, "Audio capabilities devices=$devices sources=$sources sampleRates=$rates bitrates=$bitrates")
    return AudioCapabilities(devices, sources, rates, bitrates)
}
