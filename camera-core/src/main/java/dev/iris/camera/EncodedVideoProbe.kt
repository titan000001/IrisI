// SPDX-License-Identifier: GPL-3.0-or-later
package dev.iris.camera

import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecInfo.EncoderCapabilities
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build

internal data class EncoderChoice(
    val name: String,
    val mime: String,
    val bitrateRange: IntRange,
    val main10: Boolean = true,
    val profile: Int = CodecProfileLevel.HEVCProfileMain10,
)

internal const val ENCODER_PRIORITY_REALTIME = 0
internal const val ENCODER_LATENCY_FRAMES = 2

internal object EncodedVideoProbe {
    private data class Encoder(val info: MediaCodecInfo, val mime: String, val caps: CodecCapabilities)

    private val hevcProfiles = listOf(CodecProfileLevel.HEVCProfileMain10, CodecProfileLevel.HEVCProfileMain)
    private val avcProfiles = listOf(CodecProfileLevel.AVCProfileHigh, CodecProfileLevel.AVCProfileMain)
    private val av1Profiles: List<Int>
        get() = if (Build.VERSION.SDK_INT >= 29) {
            listOf(CodecProfileLevel.AV1ProfileMain10, CodecProfileLevel.AV1ProfileMain8)
        } else emptyList()

    private val encoders by lazy {
        val mimes = VideoCodec.entries.map { it.mime }
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }.flatMap { codec ->
            mimes.filter { it in codec.supportedTypes }.mapNotNull { mime ->
                runCatching { Encoder(codec, mime, codec.getCapabilitiesForType(mime)) }.getOrNull()
            }
        }.filter { CodecCapabilities.COLOR_FormatSurface in it.caps.colorFormats }.sortedWith(
            compareBy<Encoder> { Build.VERSION.SDK_INT >= 29 && !it.info.isHardwareAccelerated }
                .thenBy { mimes.indexOf(it.mime) }
        )
    }

    internal fun profileFor(main10: Boolean): Int =
        if (main10) CodecProfileLevel.HEVCProfileMain10 else CodecProfileLevel.HEVCProfileMain

    internal fun allowedProfiles(main10: Boolean): List<ColorProfile> =
        if (main10) ColorProfile.entries else listOf(ColorProfile.REC_709)

    private fun profilesFor(codec: VideoCodec): List<Int> = when (codec) {
        VideoCodec.HEVC -> hevcProfiles
        VideoCodec.H264 -> avcProfiles
        VideoCodec.AV1 -> av1Profiles
    }

    private fun isTenBitProfile(codec: VideoCodec, profile: Int): Boolean = when (codec) {
        VideoCodec.HEVC -> profile == CodecProfileLevel.HEVCProfileMain10
        VideoCodec.H264 -> false
        VideoCodec.AV1 -> Build.VERSION.SDK_INT >= 29 && profile == CodecProfileLevel.AV1ProfileMain10
    }

    fun find(size: Dimensions, fps: Int, codec: VideoCodec = VideoCodec.HEVC): EncoderChoice? {
        val candidates = profilesFor(codec)
        if (candidates.isEmpty()) return null
        val requireHardware = codec != VideoCodec.HEVC
        for (targetProfile in candidates) {
            val main10 = isTenBitProfile(codec, targetProfile)
            for (encoder in encoders) {
                if (encoder.mime != codec.mime) continue
                if (requireHardware && (Build.VERSION.SDK_INT < 29 || !encoder.info.isHardwareAccelerated)) continue
                val video = encoder.caps.videoCapabilities ?: continue
                if (encoder.caps.profileLevels.none { it.profile == targetProfile }) continue
                if (!runCatching {
                        video.areSizeAndRateSupported(size.width, size.height, fps.toDouble())
                    }.getOrDefault(false)) continue
                val range = video.bitrateRange
                if (range.upper > 0) return EncoderChoice(
                    encoder.info.name,
                    encoder.mime,
                    range.lower.coerceAtLeast(1)..range.upper,
                    main10 = main10,
                    profile = targetProfile,
                )
            }
        }
        return null
    }

    fun bitrateForEncoder(requested: Int, range: IntRange) = requested.coerceIn(range)

    fun toMediaFormat(settings: VideoSettings): MediaFormat {
        val option = settings.option
        val encoder = encoders.first { it.info.name == option.encoderName && it.mime == option.mime }
        val colors = EncodedVideoProfile.forProfile(option.profile)
        val profile = when (option.codec) {
            VideoCodec.HEVC -> profileFor(option.main10)
            VideoCodec.H264 -> avcProfiles.firstOrNull { p -> encoder.caps.profileLevels.any { it.profile == p } }
                ?: CodecProfileLevel.AVCProfileBaseline
            VideoCodec.AV1 -> if (Build.VERSION.SDK_INT >= 29) {
                if (option.main10) CodecProfileLevel.AV1ProfileMain10 else CodecProfileLevel.AV1ProfileMain8
            } else 0
        }
        return MediaFormat.createVideoFormat(option.mime, option.size.width, option.size.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateForEncoder(settings.bitrate, option.bitrateRange))
            setInteger(MediaFormat.KEY_FRAME_RATE, option.fps)
            if (Build.VERSION.SDK_INT >= 30) {
                setInteger(MediaFormat.KEY_PIXEL_ASPECT_RATIO_WIDTH, 1)
                setInteger(MediaFormat.KEY_PIXEL_ASPECT_RATIO_HEIGHT, 1)
            }
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_PROFILE, profile)
            if (Build.VERSION.SDK_INT >= 30) {
                // Recording is realtime work. Ask the encoder for realtime priority and
                // a short frame queue so backpressure reaches the renderer early in a
                // take instead of accumulating under sustained 4K load.
                setInteger(MediaFormat.KEY_PRIORITY, ENCODER_PRIORITY_REALTIME)
                setInteger(MediaFormat.KEY_LATENCY, ENCODER_LATENCY_FRAMES)
            }
            val cbr = EncoderCapabilities.BITRATE_MODE_CBR
            if (encoder.caps.encoderCapabilities?.isBitrateModeSupported(cbr) == true) {
                setInteger(MediaFormat.KEY_BITRATE_MODE, cbr)
            }
            setInteger(MediaFormat.KEY_COLOR_STANDARD, colors.standard)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, colors.transfer)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }
    }
}
