package dev.iris.camera

import android.annotation.TargetApi
import android.content.Context
import android.media.MediaCodec
import android.media.MediaMuxer
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.math.abs

/** Derive each PTS from its index, never accumulating 24/30 fps rounding error. */
internal fun timelapsePtsUs(index: Long, fps: Int): Long = index * 1_000_000L / fps

/** Silent Main10 recorder. The render thread supplies interval-gated P010 images. */
@TargetApi(33)
internal class TimelapseRecorder(
    private val context: Context, private val option: VideoOption, private val session: CreativeSession,
) : AutoCloseable {
    private val settings = VideoSettings(option, session.settings.timelapseBitrate.coerceIn(option.bitrateRange), AudioSettings())
    private val codec = MediaCodec.createByCodecName(option.encoderName)
    private var input: Surface? = null
    private var writer: P010Writer? = null

    fun prepare(): P010Sink {
        val format = EncodedVideoProbe.toMediaFormat(settings)
        Log.i(VERIFY, "Timelapse intervalMs=${session.settings.timelapseIntervalMs} profile=${option.profile} format=$format")
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = codec.createInputSurface().also { input = it }
        codec.start()
        return P010Writer(surface, option).also { writer = it }
    }

    suspend fun record(render: RenderSession, orientation: Int, poll: suspend () -> Unit): String =
        publishVideo(context) { fd, filename ->
            val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val info = MediaCodec.BufferInfo()
            var track = -1
            var frames = 0L
            var firstUs = 0L
            var eos = false
            fun drain() {
                while (!eos) {
                    val index = codec.dequeueOutputBuffer(info, 0)
                    when {
                        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(track < 0)
                            track = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                        }
                        index >= 0 -> try {
                            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                check(track >= 0)
                                if (frames == 0L) firstUs = info.presentationTimeUs
                                val pts = timelapsePtsUs(frames, option.fps)
                                check(abs(info.presentationTimeUs - firstUs - pts) <= 2L) { "Unexpected timelapse PTS" }
                                info.presentationTimeUs = pts
                                val packet = MediaCodec.BufferInfo().apply {
                                    set(info.offset, info.size, pts, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                                }
                                muxer.writeSampleData(track, checkNotNull(codec.getOutputBuffer(index)), packet)
                                frames++
                            }
                            eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        } finally {
                            codec.releaseOutputBuffer(index, false)
                        }
                        else -> return
                    }
                }
            }
            try {
                muxer.setOrientationHint(orientation)
                render.beginRecording()
                session.update { it.copy(phase = CreativePhase.ACTIVE) }
                val start = System.nanoTime()
                var lastTick = 0L
                while (session.commands.tryReceive().getOrNull() != CameraIntent.StopTimelapse) {
                    poll()
                    drain()
                    val elapsed = (System.nanoTime() - start) / 1_000_000
                    if (elapsed - lastTick >= 100) {
                        session.update { it.copy(elapsedMs = elapsed) }
                        lastTick = elapsed
                    }
                }
                session.update { it.copy(phase = CreativePhase.SAVING) }
                val gpu = render.endRecording()
                Log.i(VERIFY, "Timelapse GPU file=$filename $gpu")
                check(gpu.submitted > 0 && gpu.matchesOutput(option) && !gpu.baked) { "Timelapse grade unavailable" }
                codec.signalEndOfInputStream()
                val deadline = System.nanoTime() + 5_000_000_000L
                while (!eos) {
                    check(System.nanoTime() < deadline) { "Timelapse encoder EOS timeout" }
                    drain()
                    if (!eos) delay(5)
                }
                check(track >= 0 && frames == gpu.submitted) { "Missing timelapse samples" }
                muxer.endVideoTrack(track, timelapsePtsUs(frames, option.fps))
                muxer.stop()
            } finally {
                muxer.release()
            }
            fd.sync()
            currentCoroutineContext().ensureActive()
            EncodedVideoInspection.inspect(fd, filename, settings, option.profile == ColorProfile.LOG, orientation, frames)
        }.first.also { Log.i(VERIFY, "Timelapse saved file=$it") }

    override fun close() {
        try {
            writer?.close()
        } finally {
            input?.release()
            codec.release()
        }
    }
}
