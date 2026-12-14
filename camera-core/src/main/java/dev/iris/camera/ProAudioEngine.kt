package dev.iris.camera

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder.AudioSource
import android.util.Log
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/** One PCM source for the meter and AAC. The video worker pulls without blocking camera/codec drains. */
internal class ProAudioEngine(context: Context, private val settings: AudioSettings) : AutoCloseable {
    private val rate = settings.sampleRate
    private val source = when (settings.source) {
        MicSource.CAMCORDER -> AudioSource.CAMCORDER
        MicSource.MIC -> AudioSource.MIC
        MicSource.UNPROCESSED -> AudioSource.UNPROCESSED
    }
    private val device = settings.deviceId?.let { id ->
        context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.id == id } ?: error("Selected microphone disconnected")
    }
    private val input = open()
    private val channels = input.channelCount
    private val pcm = ShortArray(1024 * channels)
    private val stamp = AudioTimestamp()
    private val peaks = IntArray(channels)
    private val power = DoubleArray(channels)
    private var windowFrames = 0
    private var readFrames = 0L
    private var firstPtsUs: Long? = null
    private var queuedFrames = 0L
    private var lastReadNs = System.nanoTime()
    private var lastMeterRecording: Boolean? = null
    private var lastMeterLogNs = 0L

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord {
        for (mask in listOf(AudioFormat.CHANNEL_IN_STEREO, AudioFormat.CHANNEL_IN_MONO)) {
            val min = AudioRecord.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) continue
            val candidate = try {
                AudioRecord(source, rate, mask, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, rate))
            } catch (_: IllegalArgumentException) {
                continue
            }
            try {
                check(candidate.state == AudioRecord.STATE_INITIALIZED && candidate.sampleRate == rate)
                if (device != null) check(candidate.setPreferredDevice(device)) { "Microphone routing rejected" }
                candidate.startRecording()
                check(candidate.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                Log.i(VERIFY, "AudioRecord source=${candidate.audioSource} rate=${candidate.sampleRate} " +
                    "channels=${candidate.channelCount} preferred=${device?.id} routed=${candidate.routedDevice?.id}")
                return candidate
            } catch (e: Exception) {
                candidate.release()
                Log.w(VERIFY, "Microphone rejected channel mask $mask", e)
            }
        }
        error("Microphone unavailable at $rate Hz")
    }

    fun encoder(): MediaCodec {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, settings.bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, pcm.size * 2)
        }
        val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format)
            ?: error("Selected AAC format unavailable")
        val codec = MediaCodec.createByCodecName(name)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            return codec
        } catch (e: Throwable) {
            codec.release()
            throw e
        }
    }

    fun poll(codec: MediaCodec?, levels: (List<AudioLevel>) -> Unit) {
        val count = input.read(pcm, 0, pcm.size, AudioRecord.READ_NON_BLOCKING)
        val now = System.nanoTime()
        check(count >= 0) { "AudioRecord read failed ($count)" }
        if (count == 0) {
            check(now - lastReadNs < 2_000_000_000L) { "Microphone stalled" }
            return
        }
        lastReadNs = now
        val frames = count / channels
        if (codec != null) {
            if (firstPtsUs == null) {
                val routed = input.routedDevice?.id
                Log.i(VERIFY, "Recording microphone requested=$settings routed=$routed channels=$channels")
                check(device == null || routed == device.id) { "Selected microphone route unconfirmed" }
                // Match the renderer's MONOTONIC presentation timestamps. Ignore impossible HAL counters.
                val clock = now - frames * 1_000_000_000L / rate
                val anchor = if (input.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS)
                    stamp.nanoTime + (readFrames - stamp.framePosition) * 1_000_000_000L / rate else clock
                firstPtsUs = (anchor.takeIf { abs(it - clock) < 500_000_000L } ?: clock) / 1000
                Log.i(VERIFY, "PCM firstPtsUs=$firstPtsUs readFrames=$readFrames clockDeltaUs=${(anchor - clock) / 1000}")
            }
            val index = codec.dequeueInputBuffer(20_000)
            check(index >= 0) { "AAC input stalled" }
            val buffer = checkNotNull(codec.getInputBuffer(index))
            buffer.clear()
            buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, 0, count)
            codec.queueInputBuffer(index, 0, count * 2, nextPtsUs(), 0)
            queuedFrames += frames
        }
        readFrames += frames
        for (i in 0 until count) {
            val c = i % channels
            val value = abs(pcm[i].toInt())
            peaks[c] = maxOf(peaks[c], value)
            power[c] += value.toDouble() * value
        }
        windowFrames += frames
        if (windowFrames >= rate / 20) {
            check(device == null || input.routedDevice?.id == device.id) { "Microphone route changed" }
            val reading = List(channels) { c ->
                AudioLevel(db(peaks[c].toDouble()), db(sqrt(power[c] / windowFrames)))
            }
            val recording = codec != null
            if (lastMeterRecording != recording || now - lastMeterLogNs >= 1_000_000_000L) {
                Log.i(VERIFY, "PCM meter recording=$recording rate=$rate channels=$channels levels=$reading")
                lastMeterRecording = recording
                lastMeterLogNs = now
            }
            levels(reading)
            windowFrames = 0
            peaks.fill(0)
            power.fill(0.0)
        }
    }

    val capturedUntilUs get() = nextPtsUs()

    fun finish(codec: MediaCodec) {
        val index = codec.dequeueInputBuffer(250_000)
        check(index >= 0) { "AAC finish stalled" }
        codec.queueInputBuffer(index, 0, 0, nextPtsUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
    }

    private fun nextPtsUs() = (firstPtsUs ?: 0) + queuedFrames * 1_000_000L / rate
    private fun db(value: Double) = (20 * log10(value / 32768.0)).coerceAtLeast(-96.0).toFloat()

    override fun close() {
        try {
            input.stop()
        } finally {
            input.release()
        }
    }
}
