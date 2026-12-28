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
import android.os.Process
import android.util.Log
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/** Drain the microphone independently of camera, EGL, codec and filesystem stalls. Only
 * the video worker touches AAC and the muxer. Both the meter and AAC use the same PCM. */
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
    private val blocks = PcmBuffer(channels)
    private val clock = PcmClock(rate)
    private val stamp = AudioTimestamp()
    private val peaks = IntArray(channels)
    private val power = DoubleArray(channels)
    private var windowFrames = 0
    @Volatile private var lastReadNs = System.nanoTime()
    @Volatile private var closing = false
    @Volatile private var readFailure: Exception? = null
    private var lastMeterRecording: Boolean? = null
    private var lastMeterLogNs = 0L
    private val reader = Thread(::capture, "Iris-PCM").apply { start() }

    private fun capture() {
        var position = 0L
        try {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
            while (!closing) {
                val block = blocks.acquire()
                if (closing) break
                val count = input.read(block.samples, 0, block.samples.size, AudioRecord.READ_BLOCKING)
                if (closing) break
                check(count > 0 && count % channels == 0) { "AudioRecord read failed ($count)" }
                lastReadNs = System.nanoTime()
                block.readNs = lastReadNs
                block.position = position
                block.count = count
                position += count / channels
                blocks.publish(block)
            }
        } catch (e: Exception) {
            if (!closing) readFailure = e
        }
    }

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord {
        for (mask in listOf(AudioFormat.CHANNEL_IN_STEREO, AudioFormat.CHANNEL_IN_MONO)) {
            val min = AudioRecord.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) continue
            val candidate = try {
                // Keep at least half a second of PCM16 for both mono and stereo during encoder stalls.
                val halfSecondBytes = rate * Integer.bitCount(mask)
                AudioRecord(source, rate, mask, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, halfSecondBytes))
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
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PcmBuffer.FRAMES * channels * 2)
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

    /** Leave the block queued when AAC is full, so that the worker can drain its output. */
    fun poll(codec: MediaCodec?, levels: (List<AudioLevel>) -> Unit): Boolean {
        readFailure?.let { throw it }
        val now = System.nanoTime()
        val block = blocks.peek() ?: run {
            check(now - lastReadNs < 2_000_000_000L) { "Microphone stalled" }
            return false
        }
        val pcm = block.samples
        val count = block.count
        val frames = count / channels
        if (codec != null) {
            if (clock.firstUs == null) {
                val routed = input.routedDevice?.id
                Log.i(VERIFY, "Recording microphone requested=$settings routed=$routed channels=$channels")
                check(device == null || routed == device.id) { "Selected microphone route unconfirmed" }
                // Match the renderer's MONOTONIC presentation timestamps. Ignore impossible HAL counters.
                val anchor = if (input.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS)
                    stamp.nanoTime + (block.position - stamp.framePosition) * 1_000_000_000L / rate else null
                clock.start(block.readNs, frames, anchor)
                Log.i(VERIFY, "PCM firstPtsUs=" + clock.firstUs + " readFrames=" + block.position +
                    " halNs=" + anchor + " readNs=" + block.readNs)
            }
            val index = codec.dequeueInputBuffer(0)
            if (index < 0) return false
            val buffer = checkNotNull(codec.getInputBuffer(index))
            buffer.clear()
            buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, 0, count)
            codec.queueInputBuffer(index, 0, count * 2, clock.nextUs, 0)
            clock.advance(frames)
        }
        for (i in 0 until count) {
            val c = i % channels
            val value = abs(pcm[i].toInt())
            peaks[c] = maxOf(peaks[c], value)
            power[c] += value.toDouble() * value
        }
        blocks.release(block)
        windowFrames += frames
        if (windowFrames >= rate / 20) {
            check(device == null || input.routedDevice?.id == device.id) { "Microphone route changed" }
            val reading = List(channels) { c ->
                AudioLevel(db(peaks[c].toDouble()), db(sqrt(power[c] / windowFrames)))
            }
            val recording = codec != null
            if (lastMeterRecording != recording || now - lastMeterLogNs >= 1_000_000_000L) {
                val lagUs = if (recording) now / 1000 - clock.nextUs else null
                Log.i(VERIFY, "PCM meter recording=$recording rate=$rate channels=$channels levels=$reading " +
                    "queuedFrames=" + clock.frames + " lagUs=$lagUs bufferFrames=" + input.bufferSizeInFrames +
                    " backlogBlocks=" + blocks.queued + " readerAgeUs=" + (System.nanoTime() - lastReadNs).coerceAtLeast(0L) / 1000)
                lastMeterRecording = recording
                lastMeterLogNs = now
            }
            levels(reading)
            windowFrames = 0
            peaks.fill(0)
            power.fill(0.0)
        }
        return blocks.queued > 0
    }

    val capturedUntilUs get() = clock.nextUs
    val backlogged get() = blocks.queued > 3

    fun finish(codec: MediaCodec): Boolean {
        val index = codec.dequeueInputBuffer(0)
        if (index < 0) return false
        codec.queueInputBuffer(index, 0, 0, clock.nextUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        return true
    }

    private fun db(value: Double) = (20 * log10(value / 32768.0)).coerceAtLeast(-96.0).toFloat()

    override fun close() {
        closing = true
        reader.interrupt()
        try {
            input.stop()
        } finally {
            try {
                reader.join(1000)
                if (reader.isAlive) Log.w(VERIFY, "PCM reader did not stop promptly")
            } finally {
                input.release()
            }
        }
    }
}
