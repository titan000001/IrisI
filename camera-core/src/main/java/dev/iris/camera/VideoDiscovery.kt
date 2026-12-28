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
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.util.Log

/** Per discovery pass. Both physical outputs and the opened device constrain a route. */
internal class VideoDiscovery(private val manager: CameraManager, audioManager: AudioManager) {
    private data class Streams(
        val durations: Map<Dimensions, Long>,
        val raw: Map<Dimensions, Long>,
        val rates: Set<IntRange>,
        val constraints: Map<Long, Set<Long>>,
        val curvePoints: Int,
    ) {
        fun supports(size: Dimensions, fps: Int) = durations[size]?.let { supportsCadence(it, fps) } == true
    }

    private val audio by lazy { audioManager.discoverAudio() }
    private val cameras = mutableMapOf<String, Streams>()
    private val encoders = mutableMapOf<Pair<Dimensions, Int>, EncoderChoice?>()

    private fun read(id: String) = cameras.getOrPut(id) {
        val c = manager.getCameraCharacteristics(id)
        val map = requireNotNull(c[Keys.SCALER_STREAM_CONFIGURATION_MAP])
        val durations = map.getOutputSizes(SurfaceTexture::class.java).orEmpty().associate { s ->
            Dimensions(s.width, s.height) to map.getOutputMinFrameDuration(SurfaceTexture::class.java, s)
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
        val raw = if (c[Keys.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT] in setOf(
                Keys.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB, Keys.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG,
                Keys.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG, Keys.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR) &&
            CaptureResult.COLOR_CORRECTION_GAINS in results && CaptureResult.COLOR_CORRECTION_TRANSFORM in results &&
            c[Keys.SENSOR_INFO_WHITE_LEVEL] != null && c[Keys.SENSOR_BLACK_LEVEL_PATTERN] != null) {
            map.getOutputSizes(ImageFormat.RAW_SENSOR).orEmpty().associate { size ->
                Dimensions(size.width, size.height) to map.getOutputMinFrameDuration(ImageFormat.RAW_SENSOR, size)
            }
        } else emptyMap()
        Streams(durations, raw, rates, profiles, points)
    }

    /** Still-sized OES and silent Main10 admission are independent of microphone availability. */
    fun creative(lens: LensCapabilities): LensCapabilities {
        val child = read(lens.key)
        val paint = mutableMapOf<LensRoute, Dimensions>()
        val options = mutableListOf<VideoOption>()
        for (route in lens.routes) {
            val camera = manager.getCameraCharacteristics(route.cameraId)
            if (camera[Keys.CONTROL_AE_LOCK_AVAILABLE] != true || camera[Keys.CONTROL_AWB_LOCK_AVAILABLE] != true ||
                CaptureRequest.CONTROL_AE_LOCK !in camera.availableCaptureRequestKeys ||
                CaptureRequest.CONTROL_AWB_LOCK !in camera.availableCaptureRequestKeys ||
                CaptureResult.CONTROL_AE_LOCK !in camera.availableCaptureResultKeys ||
                CaptureResult.CONTROL_AWB_LOCK !in camera.availableCaptureResultKeys) continue
            val parent = read(route.cameraId)
            val streams = if (route is LensRoute.LogicalZoomRatio) parent.durations.keys
                else parent.durations.keys.intersect(child.durations.keys)
            streams.maxByOrNull { it.area }?.let { paint[route] = it }
            if (Build.VERSION.SDK_INT < 33) continue // YCBCR_P010 ImageWriter
            // Timelapse cadence is independent of camera fps. Prefer the largest wide
            // stream within the existing live preview budget, then other advertised sizes.
            val sizes = streams.filter { it.width % 2 == 0 && it.height % 2 == 0 }
                .sortedWith(compareBy<Dimensions> { !VideoCrop.wide(it) }
                    .thenBy { it.area > PREVIEW_PIXEL_BUDGET }.thenByDescending { it.area })
            for (fps in CreativeStatus.rates) {
                for (size in sizes) {
                    val rate = parent.rates.filter { it.first > 0 && parent.supports(size, it.last) &&
                        (route is LensRoute.LogicalZoomRatio || child.supports(size, it.last)) }
                        .minWithOrNull(compareBy<IntRange> { kotlin.math.abs(it.last - fps) }
                            .thenByDescending { it.first }) ?: continue
                    val key = size to fps
                    if (key !in encoders) encoders[key] = EncodedVideoProbe.find(size, fps)
                    val codec = encoders[key]?.takeIf { it.main10 } ?: continue
                    for (profile in listOf(ColorProfile.LOG, ColorProfile.REC_709)) {
                        options += VideoOption(size, false, fps, profile, codec.name, codec.mime,
                            codec.bitrateRange, route, rate, main10 = true)
                    }
                    break
                }
            }
        }
        Log.i(VERIFY, "Creative key=" + lens.key + " lightPaint=" + paint.values + " timelapse=" +
            options.map { it.size to it.fps }.distinct())
        return lens.copy(timelapseOptions = options, lightPaintSizes = paint)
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
        val admitted = options.groupBy { it.pipeline }.flatMap { (pipeline, choices) ->
            val sizes = EncodedVideoLadder.candidates(choices.map { it.size }, lens.activeArray)
            val gate = sizes.firstOrNull { it.openGate }?.size
            Log.i(VERIFY, "Video capabilities key=${lens.key} pipeline=$pipeline raw=${child.raw} " +
                "rates=${choices.map { it.fps }.distinct()} gate=$gate sizes=${sizes.map { it.size }}")
            choices.map { it.copy(openGate = it.size == gate) }
        }.sortedByDescending { it.size.area }
        return VideoCapabilities(admitted, child.constraints, child.curvePoints, audio)
    }

    private fun combinations(lens: LensCapabilities, route: LensRoute, child: Streams, parent: Streams) = buildList {
        val rates = (child.rates intersect parent.rates).filter { it.first > 0 }
            .sortedByDescending { it.first }.distinctBy { it.last }
        // Only the GPU input consumes sensor bandwidth. The display is downstream of GL.
        val clean = if (route is LensRoute.LogicalZoomRatio) parent.durations.keys
            else child.durations.keys.intersect(parent.durations.keys)
        for (range in rates) {
            val fps = range.last
            fun offer(size: Dimensions, input: Dimensions, pipeline: VideoPipelineMode) {
                val key = size to fps
                if (key !in encoders) encoders[key] = EncodedVideoProbe.find(size, fps)
                val codec = encoders[key] ?: return
                for (profile in EncodedVideoProbe.allowedProfiles(codec.main10)) {
                    val hlg = profile == ColorProfile.HLG_10BIT
                    if (hlg && (Build.VERSION.SDK_INT < 33 || !allowsHlg(pipeline,
                            DynamicRangeProfiles.HLG10 in child.constraints,
                            DynamicRangeProfiles.HLG10 in parent.constraints))) continue
                    add(VideoOption(size, false, fps, profile, codec.name, codec.mime, codec.bitrateRange,
                        route, range, pipeline = pipeline, inputSize = input, main10 = codec.main10,
                        hlgInput = hlg && pipeline == VideoPipelineMode.CLEAN_GPU))
                }
            }
            for ((size) in EncodedVideoLadder.candidates(clean.toList(), lens.activeArray)) {
                if (parent.supports(size, fps) && (route is LensRoute.LogicalZoomRatio || child.supports(size, fps))) {
                    offer(size, size, VideoPipelineMode.CLEAN_GPU)
                }
            }
            if (!lens.rawSensorSupported || route is LensRoute.LogicalZoomRatio) continue
            val raw = child.raw.filter { (size, ns) ->
                VideoCrop.native(size, lens.activeArray) && supportsCadence(ns, fps)
            }.keys.maxByOrNull { it.area } ?: continue
            for ((size) in EncodedVideoLadder.candidates(child.durations.keys.toList() + raw, lens.activeArray)) {
                if (size.width <= raw.width && size.height <= raw.height) offer(size, raw, VideoPipelineMode.RAW_ISP)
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
