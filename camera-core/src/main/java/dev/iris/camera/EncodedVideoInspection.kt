package dev.iris.camera

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.util.Log
import java.io.FileDescriptor
import kotlin.math.roundToInt

/** Inspect finished muxer output before publication. Never use a request as proof of output. */
internal object EncodedVideoInspection {
    private fun MediaFormat.int(key: String) = if (containsKey(key)) getInteger(key) else null

    private fun MediaFormat.sequenceData(): ByteArray? = getByteBuffer("csd-0")?.duplicate()?.let {
        ByteArray(it.remaining()).also { bytes -> it.get(bytes) }
    }

    private fun MediaFormat.sequence(): HevcSequenceInfo? {
        if (getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_VIDEO_HEVC) return null
        return sequenceData()?.let { HevcSequenceInfo.parseAnnexB(it) }
    }

    /** Baseline, Main and High SPS profiles imply 8-bit AVC. Higher profiles are unverified. */
    private fun avcDepth(data: ByteArray?): Int? {
        if (data == null) return null
        val start = data.indexOfFirst { it != 0.toByte() }
        if (start !in 2..3 || start + 2 >= data.size || data[start].toInt() != 1 ||
            data[start + 1].toInt() and 31 != 7) return null
        return 8.takeIf { data[start + 2].toInt() in listOf(66, 77, 100) }
    }

    /** Parse ISO BMFF AV1CodecConfigurationRecord (av1C) bit depth without guessing. */
    internal fun av1Depth(data: ByteArray?): Int? {
        if (data == null || data.size < 4) return null
        val markerAndVersion = data[0].toInt() and 0xFF
        if (markerAndVersion != 0x81) return null
        val flags = data[2].toInt() and 0xFF
        val highBitdepth = (flags and 0x40) != 0
        val twelveBit = (flags and 0x20) != 0
        return when {
            !highBitdepth -> 8
            twelveBit -> 12
            else -> 10
        }
    }

    fun telemetry(video: MediaFormat, audio: MediaFormat?, logAccepted: Boolean = false): EncoderTelemetry {
        val mime = requireNotNull(video.getString(MediaFormat.KEY_MIME))
        val depth = when (mime) {
            MediaFormat.MIMETYPE_VIDEO_AVC -> avcDepth(video.sequenceData())
            VideoCodec.AV1.mime -> av1Depth(video.sequenceData())
            else -> runCatching { video.sequence()?.lumaBits }.getOrNull()
        }
        val standard = video.int(MediaFormat.KEY_COLOR_STANDARD)
        val transfer = video.int(MediaFormat.KEY_COLOR_TRANSFER)
        val colors = if (standard != null && transfer != null) EncodedVideoProfile(standard, transfer) else null
        return EncoderTelemetry(
            size = Dimensions(video.getInteger(MediaFormat.KEY_WIDTH), video.getInteger(MediaFormat.KEY_HEIGHT)),
            mime = mime, bitrate = video.int(MediaFormat.KEY_BIT_RATE),
            profile = when (colors) {
                EncodedVideoProfile.hlg -> ColorProfile.HLG_10BIT.takeIf { depth == 10 }
                EncodedVideoProfile.sdr -> if (logAccepted) ColorProfile.LOG else ColorProfile.REC_709
                else -> null
            },
            bitDepth = depth, colorStandard = standard, colorTransfer = transfer,
            audioMime = audio?.getString(MediaFormat.KEY_MIME),
            sampleRate = audio?.int(MediaFormat.KEY_SAMPLE_RATE),
            channels = audio?.int(MediaFormat.KEY_CHANNEL_COUNT),
            audioBitrate = audio?.int(MediaFormat.KEY_BIT_RATE),
        )
    }

    private class Track(val format: MediaFormat) {
        var bytes = 0L
        var count = 0L
        var lastUs = -1L
        var maxDeltaUs = 0L
        var monotonic = true
        var firstUs = Long.MAX_VALUE
        val durationUs = format.getLong(MediaFormat.KEY_DURATION)
        val bitrate get() = (bytes * 8_000_000.0 / durationUs).roundToInt()
        val rate get() = count * 1_000_000.0 / durationUs
    }

    private fun tracks(fd: FileDescriptor, timelapseFps: Int?): Pair<Track, Track?> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(fd)
            val tracks = (0 until extractor.trackCount).associateWith { index ->
                extractor.selectTrack(index)
                Track(extractor.getTrackFormat(index))
            }
            val video = tracks.values.single { it.format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            if (timelapseFps != null) require(tracks.size == 1) { "Unexpected timelapse track" }
            val audio = if (timelapseFps != null) null else tracks.values.single { it.format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            // Count compressed payloads without allocating a full frame or counting MP4 overhead.
            while (extractor.sampleTrackIndex >= 0) {
                val track = tracks.getValue(extractor.sampleTrackIndex)
                val pts = extractor.sampleTime
                if (track.count > 0) {
                    if (pts <= track.lastUs) track.monotonic = false
                    track.maxDeltaUs = maxOf(track.maxDeltaUs, pts - track.lastUs)
                }
                track.lastUs = pts
                track.firstUs = minOf(track.firstUs, extractor.sampleTime)
                if (timelapseFps != null) {
                    // MediaExtractor converts MP4 track ticks back into integral microseconds.
                    val expectedUs = timelapsePtsUs(track.count, timelapseFps)
                    require(kotlin.math.abs(extractor.sampleTime - track.firstUs - expectedUs) <= 20L) {
                        "Timelapse frame ${track.count} at ${extractor.sampleTime} expected $expectedUs us"
                    }
                }
                val bytes = extractor.sampleSize
                require(bytes >= 0) { "Missing encoded sample size" }
                track.bytes += bytes
                track.count++
                if (!extractor.advance()) break
            }
            require(tracks.values.all { it.durationUs > 0 && it.bytes > 0 }) { "Missing track data" }
            return video to audio
        } finally {
            extractor.release()
        }
    }

    internal data class Luma(val mean: Double, val max: Double) {
        val nonBlack get() = max > 0.0
        val lowLight get() = nonBlack && (mean < 1.0 || max <= 3.0)
    }

    // A take may legitimately fade through black. Only decode extra frames on a failed probe.
    internal fun verifyFrames(durationUs: Long, read: (Long) -> Luma): Pair<Long, Luma> {
        val middle = durationUs / 2
        val offsets = longArrayOf(middle, middle / 2, middle + middle / 2)
        var best = middle to read(middle)
        for (index in 1..offsets.lastIndex) {
            if (best.second.nonBlack) break
            val offset = offsets[index]
            val probe = read(offset)
            if (probe.nonBlack || probe.mean > best.second.mean) best = offset to probe
        }
        return best
    }

    private fun sample(fd: FileDescriptor, timeUs: Long, size: Dimensions): Luma {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(fd)
            // Bound decode memory, retain the recorded aspect ratio.
            val scale = minOf(1.0, 256.0 / maxOf(size.width, size.height))
            // Some Main10 decoders return null for scaled non-sync frames.
            val frame = checkNotNull(reader.getScaledFrameAtTime(timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                (size.width * scale).roundToInt().coerceAtLeast(1),
                (size.height * scale).roundToInt().coerceAtLeast(1))
                ?: reader.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)) {
                "Could not decode a verification frame"
            }
            try {
                val pixels = IntArray(frame.width)
                var sum = 0.0
                var max = 0.0
                for (row in 0 until frame.height) {
                    frame.getPixels(pixels, 0, frame.width, 0, row, frame.width, 1)
                    for (pixel in pixels) {
                        val y = 0.2126 * (pixel ushr 16 and 255) +
                            0.7152 * (pixel ushr 8 and 255) + 0.0722 * (pixel and 255)
                        sum += y
                        max = maxOf(max, y)
                    }
                }
                return Luma(sum / frame.width / frame.height, max)
            } finally {
                frame.recycle()
            }
        } finally {
            reader.release()
        }
    }

    fun inspect(fd: FileDescriptor, filename: String, settings: VideoSettings,
                logAccepted: Boolean, orientation: Int, timelapseFrames: Long? = null): EncoderTelemetry {
        val option = settings.option
        val (video, audio) = tracks(fd, timelapseFrames?.let { option.fps })
        Log.i(VERIFY, "MP4 file=$filename videoTrack=${video.format} audioTrack=${audio?.format}")
        val actual = telemetry(video.format, audio?.format, logAccepted).copy(
            bitrate = video.bitrate, audioBitrate = audio?.bitrate,
            audioEndDeltaUs = audio?.let { (it.firstUs - video.firstUs) + (it.durationUs - video.durationUs) },
        )
        if (actual.audioTimingWarning) {
            // Preserve the take. A late or missing audio tail should be visible after saving.
            Log.w(VERIFY, "A/V timing warning file=$filename audioEndDeltaUs=" + actual.audioEndDeltaUs)
        }
        val sequence = video.format.sequence()
        val (offset, luma) = verifyFrames(video.durationUs) {
            sample(fd, video.firstUs + it, actual.size)
        }
        val expected = (video.durationUs * option.fps / 1_000_000.0).roundToInt()
        val dropped = (expected - video.count).coerceAtLeast(0)
        val nonBlack = luma.nonBlack
        if (luma.lowLight) Log.w(VERIFY, "Low-light recording file=$filename profile=${option.profile} " +
            "meanLuma=${luma.mean} maxLuma=${luma.max}")
        val trackDetail = if (audio == null) {
            require(video.count == timelapseFrames) { "Timelapse encoded ${video.count} of $timelapseFrames frames" }
            "timelapse=true ptsVerified=true outputFps=${option.fps} audio=none"
        } else {
            "audio=${actual.audioMime} hz=${actual.sampleRate} channels=${actual.channels} " +
                "audioRequestedBps=${settings.audio.bitrate} audioMeasuredBps=${audio.bitrate} " +
                "audioTrackBps=${audio.format.int(MediaFormat.KEY_BIT_RATE)} videoTrackBps=${video.format.int(MediaFormat.KEY_BIT_RATE)} " +
                "ptsMonotonic=${video.monotonic && audio.monotonic} maxVideoDeltaUs=${video.maxDeltaUs} " +
                "audioPackets=${audio.count} maxAudioDeltaUs=${audio.maxDeltaUs} " +
                "audioDurationUs=${audio.durationUs} audioOffsetUs=${audio.firstUs - video.firstUs} " +
                "audioEndDeltaUs=" + actual.audioEndDeltaUs
        }
        Log.i(VERIFY, "Inspection file=$filename pipeline=${option.pipeline} requested=${option.profile} gate=${option.openGate} " +
            "requestedBps=${settings.bitrate} measuredBps=${video.bitrate} " +
            "durationUs=${video.durationUs} frames=${video.count} dropped=$dropped fps=${video.rate} " +
            "width=${actual.size.width} height=${actual.size.height} codec=${actual.mime} " +
            "bits=${actual.bitDepth} chromaBits=${sequence?.chromaBits} colorStandard=${actual.colorStandard} " +
            "transfer=${actual.colorTransfer} range=${video.format.int(MediaFormat.KEY_COLOR_RANGE)} " +
            "frameOffsetUs=$offset meanLuma=${luma.mean} maxLuma=${luma.max} nonBlack=$nonBlack logAccepted=$logAccepted " +
            trackDetail)
        val rotation = video.format.int(MediaFormat.KEY_ROTATION) ?: 0
        val sarW = video.format.int("sar-width") ?: 1
        val sarH = video.format.int("sar-height") ?: 1
        Log.i(VERIFY, "MP4 geometry ${option.pipeline} ${VideoCrop.center(option.inputSize, actual.size)} " +
            "rotation-degrees=$rotation SAR=$sarW/$sarH")
        require(rotation == orientation && sarW == sarH && sarW > 0) { "MP4 orientation or pixel aspect changed" }
        require(option.size == actual.size) { "Encoded size changed to ${actual.size}" }
        require(actual.mime == option.mime) { "Unexpected codec ${actual.mime}" }
        if (actual.mime == MediaFormat.MIMETYPE_VIDEO_HEVC) {
            require(sequence != null && Dimensions(sequence.width, sequence.height) == actual.size) {
                "HEVC sequence dimensions disagree with MP4"
            }
            require(sequence.lumaBits == sequence.chromaBits) { "HEVC precision mismatch" }
        }
        require(actual.bitDepth == if (option.main10) 10 else 8) {
            "Encoded precision unconfirmed for ${option.profile}"
        }
        require(actual.profile == option.profile) { "Unverified color profile ${option.profile}" }
        if (audio != null) require(actual.audioMime == MediaFormat.MIMETYPE_AUDIO_AAC &&
            actual.sampleRate == settings.audio.sampleRate && actual.channels in 1..2) { "Unexpected AAC format" }
        require(nonBlack) { "Black verification frame for ${option.profile}" }
        Log.i(VERIFY, "Inspection passed file=$filename")
        return actual
    }
}
