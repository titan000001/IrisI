// SPDX-License-Identifier: GPL-3.0-or-later
package dev.iris.camera

import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecInfo.EncoderCapabilities
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build

internal data class EncoderChoice(val name: String, val mime: String, val bitrateRange: IntRange)

internal object EncodedVideoProbe {
    private data class Encoder(val info: MediaCodecInfo, val mime: String, val caps: CodecCapabilities) {
        fun profileFor(profile: ColorProfile): Int? {
            val choices = when {
                profile == ColorProfile.HLG_10BIT && mime != MediaFormat.MIMETYPE_VIDEO_HEVC -> return null
                profile == ColorProfile.HLG_10BIT -> listOf(CodecProfileLevel.HEVCProfileMain10)
                mime == MediaFormat.MIMETYPE_VIDEO_HEVC -> listOf(CodecProfileLevel.HEVCProfileMain)
                else -> listOf(CodecProfileLevel.AVCProfileHigh, CodecProfileLevel.AVCProfileMain,
                    CodecProfileLevel.AVCProfileBaseline)
            }
            return choices.firstOrNull { id -> caps.profileLevels.any { it.profile == id } }
        }
    }

    private val encoders by lazy {
        val mimes = listOf(MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_AVC)
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }.flatMap { codec ->
            mimes.filter { it in codec.supportedTypes }.mapNotNull { mime ->
                runCatching { Encoder(codec, mime, codec.getCapabilitiesForType(mime)) }.getOrNull()
            }
        }.filter { CodecCapabilities.COLOR_FormatSurface in it.caps.colorFormats }.sortedWith(
            compareBy<Encoder> { Build.VERSION.SDK_INT >= 29 && !it.info.isHardwareAccelerated }
                .thenBy { mimes.indexOf(it.mime) }
        )
    }

    fun find(size: Dimensions, fps: Int, profile: ColorProfile): EncoderChoice? {
        for (encoder in encoders) {
            val video = encoder.caps.videoCapabilities ?: continue
            if (encoder.profileFor(profile) == null) continue
            if (!runCatching {
                    video.areSizeAndRateSupported(size.width, size.height, fps.toDouble())
                }.getOrDefault(false)) continue
            val range = video.bitrateRange
            if (range.upper > 0) return EncoderChoice(encoder.info.name, encoder.mime,
                range.lower.coerceAtLeast(1)..range.upper)
        }
        return null
    }

    fun bitrateForEncoder(requested: Int, range: IntRange) = requested.coerceIn(range)

    fun toMediaFormat(settings: VideoSettings): MediaFormat {
        val option = settings.option
        val encoder = encoders.first { it.info.name == option.encoderName && it.mime == option.mime }
        val colors = EncodedVideoProfile.forProfile(option.profile)
        return MediaFormat.createVideoFormat(option.mime, option.size.width, option.size.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateForEncoder(settings.bitrate, option.bitrateRange))
            setInteger(MediaFormat.KEY_FRAME_RATE, option.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_PROFILE, requireNotNull(encoder.profileFor(option.profile)))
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
