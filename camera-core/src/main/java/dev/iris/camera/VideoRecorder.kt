package dev.iris.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.display.DisplayManager
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Log
import android.util.Range
import android.view.Display
import android.view.OrientationEventListener
import android.view.Surface
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Single recording owner. Camera callbacks only enqueue results. All codec and muxer calls are serialized. */
internal class VideoRecorder(private val context: Context, private val manager: CameraManager) {
    private val executor = context.mainExecutor

    @SuppressLint("MissingPermission")
    suspend fun stream(
        surface: Surface, map: LensCapabilityMap, lens: LensCapabilities, preview: PreviewSpec,
        controls: StateFlow<ManualControls>, settings: VideoSettings, session: VideoSession,
        publish: (CameraTelemetry) -> Unit,
    ) {
        val option = settings.option
        val owner = CameraPreview.Owner()
        val video = MediaCodec.createByCodecName(option.encoderName)
        var input: Surface? = null
        var opening = false
        val rotation = object : OrientationEventListener(context) {
            @Volatile var degrees: Int? = null
            override fun onOrientationChanged(orientation: Int) {
                if (orientation != ORIENTATION_UNKNOWN) degrees = ((orientation + 45) / 90 * 90) % 360
            }
        }
        try {
            val format = EncodedVideoProbe.toMediaFormat(settings)
            Log.i(VERIFY, "Video configure lens=${lens.key} codec=${option.encoderName} format=$format " +
                "profile=${option.profile} preview=${preview.size} hlgPreview=${option.hlgPreview}")
            video.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            input = video.createInputSurface()
            video.start()
            currentCoroutineContext().ensureActive()
            manager.openCamera(option.route.cameraId, executor, owner.deviceCallback)
            opening = true
            val device = withTimeoutOrNull(5000) { owner.opened.await() } ?: error("Video open timed out")
            val camera = configure(owner, device, option, surface, input)
            if (rotation.canDetectOrientation()) rotation.enable()
            val pipeline = VideoRequests(owner, device, camera, surface, input, map, lens, preview,
                option, controls, session, publish)
            ProAudioEngine(context, settings.audio).use { mic ->
                pipeline.submit()
                while (!session.requested) {
                    pipeline.poll()
                    mic.poll(null) { levels -> session.update { it.copy(levels = levels) } }
                    delay(6)
                }
                val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
                val angle = rotation.degrees ?: (360 - (display?.rotation ?: Surface.ROTATION_0) * 90) % 360
                val orientation = ((preview.sensorOrientation ?: 0) +
                    (if (lens.facing == Facing.FRONT) -angle else angle) + 360) % 360
                try {
                    val clip = publishVideo(context) { fd, filename ->
                        record(fd, filename, settings, session, pipeline, orientation, video, mic)
                    }
                    Log.i(VERIFY, "Saved video file=${clip.first} actual=${clip.second}")
                    session.update { it.copy(lastSavedPath = clip.first, actual = clip.second) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    Log.e(VERIFY, "Video recording failed", failure)
                    session.update { it.copy(error = failure.message ?: "Recording failed", actual = null) }
                }
            }
        } finally {
            rotation.disable()
            try {
                if (opening) withContext(NonCancellable) { owner.close(option.route.cameraId) }
            } finally {
                input?.release()
                video.release()
            }
        }
    }

    private suspend fun configure(
        owner: CameraPreview.Owner, device: CameraDevice, option: VideoOption,
        preview: Surface, input: Surface,
    ): CameraCaptureSession {
        val outputs = listOf(preview, input).map { surface ->
            OutputConfiguration(surface).apply {
                (option.route as? LensRoute.LogicalPhysicalSurface)?.let { setPhysicalCameraId(it.physicalId) }
                if (Build.VERSION.SDK_INT >= 33) {
                    if (surface === input) setTimestampBase(OutputConfiguration.TIMESTAMP_BASE_MONOTONIC)
                    if (option.profile == ColorProfile.HLG_10BIT && (surface === input || option.hlgPreview)) {
                        setDynamicRangeProfile(DynamicRangeProfiles.HLG10)
                    }
                }
            }
        }
        val configured = CompletableDeferred<CameraCaptureSession?>()
        owner.configuring.set(configured)
        device.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
            outputs, executor, owner.sessionCallback(configured)))
        return withTimeoutOrNull(5000) { configured.await() } ?: error("Camera rejected preview and video outputs")
    }

    private suspend fun record(
        fd: FileDescriptor, filename: String, settings: VideoSettings, session: VideoSession,
        pipeline: VideoRequests, orientation: Int, video: MediaCodec, mic: ProAudioEngine,
    ): EncoderTelemetry {
        val aac = mic.encoder()
        val log = pipeline.log
        var verified = false
        try {
            val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                muxer.setOrientationHint(orientation)
                val tracks = Tracks(video, aac, muxer) { v, a ->
                    val output = EncodedVideoInspection.telemetry(v, a, log?.confirmed == true)
                    session.update { it.copy(actual = output) }
                }
                log?.beginRecording()
                pipeline.submit(recording = true)
                val start = System.nanoTime()
                Log.i(VERIFY, "Recording file=$filename rotation=$orientation")
                try {
                    while (!session.stopping && currentCoroutineContext().isActive) {
                        pipeline.poll()
                        tracks.drain()
                        val elapsed = (System.nanoTime() - start) / 1_000_000
                        mic.poll(aac) { levels ->
                            session.update { it.copy(levels = levels, elapsedMs = elapsed) }
                        }
                        check(elapsed < 5000 || tracks.started) { "No encoded samples" }
                        delay(4)
                    }
                } catch (_: CancellationException) {
                    // Activity pause / surface loss. Finalize the current take before releasing the camera.
                }
                withContext(NonCancellable) {
                    session.stop()
                    pipeline.stop(tracks) { mic.poll(aac) {} }
                    verified = log?.endRecording() == true
                    if (log != null) Log.i(VERIFY, "IspLogAdmission file=$filename accepted=$verified")
                    tracks.drain()
                    mic.finish(aac)
                    video.signalEndOfInputStream()
                    val deadline = System.nanoTime() + 5_000_000_000L
                    while (!tracks.done) {
                        check(System.nanoTime() < deadline) { "Encoder EOS timeout" }
                        tracks.drain()
                        if (!tracks.done) delay(4)
                    }
                    check(tracks.started) { "No muxable samples" }
                    muxer.stop()
                }
            } finally {
                muxer.release()
            }
        } finally {
            aac.release()
        }
        fd.sync()
        return EncodedVideoInspection.inspect(fd, filename, settings, verified)
    }

    private inner class VideoRequests(
        private val owner: CameraPreview.Owner, private val device: CameraDevice,
        private val camera: CameraCaptureSession, private val preview: Surface, private val input: Surface,
        private val map: LensCapabilityMap, private val lens: LensCapabilities, spec: PreviewSpec,
        private val option: VideoOption, private val controls: StateFlow<ManualControls>,
        private val session: VideoSession, private val publish: (CameraTelemetry) -> Unit,
    ) {
        private val route = option.route
        private val bound = (route as? LensRoute.LogicalPhysicalSurface)?.physicalId
        private val manual = ManualRequests(lens, spec, lens.activeArray ?: map.activeArrays[route.cameraId],
            bound, map.capabilitiesById[route.cameraId], 1_000_000_000L / option.fps)
        val log = if (option.profile == ColorProfile.LOG) IspLogAdmission(option.logPoints) else null
        private var previous: ManualControls? = null
        private var recording = false
        private var lastFrame = System.nanoTime()
        private var revision = 0L
        private var reported = 0L
        private var lastSequence = -1
        @Volatile private var completedSequence = -1
        private val callback = object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureSequenceCompleted(session: CameraCaptureSession, sequenceId: Int, frameNumber: Long) {
                completedSequence = sequenceId
            }

            override fun onCaptureSequenceAborted(session: CameraCaptureSession, sequenceId: Int) {
                completedSequence = sequenceId
            }

            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest,
                                            result: TotalCaptureResult) {
                owner.results.trySend(result)
            }

            override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                Log.w(VERIFY, "Video capture failed frame=${failure.frameNumber} reason=${failure.reason}")
            }
        }

        fun submit(recording: Boolean = false) {
            val next = controls.value
            fun request(value: ManualControls): CaptureRequest.Builder? {
                val b = manual.builder(device, CameraDevice.TEMPLATE_RECORD, value)
                b.addTarget(preview)
                if (recording) b.addTarget(input)
                if (route is LensRoute.LogicalZoomRatio && Build.VERSION.SDK_INT >= 30) {
                    b.set(CaptureRequest.CONTROL_ZOOM_RATIO, route.ratio)
                }
                if (!manual.apply(b, value)) return null
                if (!value.manualExposure) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    Range(option.aeRange.first, option.aeRange.last))
                log?.apply(b)
                return b
            }
            var applied = next
            val builder = request(next) ?: run {
                if (previous != null && recording == this.recording) return
                applied = ManualControls()
                checkNotNull(request(applied))
            }
            builder.setTag(++revision to recording)
            lastSequence = camera.setSingleRepeatingRequest(builder.build(), executor, callback)
            for (trigger in manual.triggers(previous, applied)) {
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, trigger)
                camera.captureSingleRequest(builder.build(), executor, callback)
            }
            previous = applied
            this.recording = recording
        }

        fun poll(finishing: Boolean = false) {
            while (true) {
                val pending = owner.results.tryReceive()
                pending.exceptionOrNull()?.let { throw it }
                val result = pending.getOrNull() ?: break
                lastFrame = System.nanoTime()
                val child = result.physicalResult(route)
                val frame = result.telemetry(device.id, route, map, child)
                manual.observe(child ?: result, frame.capture)
                val tag = result.request.tag as Pair<*, *>
                // Preview results can arrive after beginRecording. Only encoder-targeted frames
                // can prove that the requested curve was honored during a take.
                if (log != null && tag.second == recording) {
                    val ok = log.observe(child?.takeIf { it[CaptureResult.TONEMAP_CURVE] != null } ?: result)
                    session.update { it.copy(logAccepted = ok) }
                }
                val sequence = tag.first as Long
                if (sequence > reported) {
                    reported = sequence
                    Log.i(VERIFY, "Video TotalCaptureResult revision=$sequence frame=${result.frameNumber} " +
                        "recording=${tag.second} bound=$bound requestedFps=${option.fps} " +
                        "fpsRange=${result[CaptureResult.CONTROL_AE_TARGET_FPS_RANGE]} " +
                        "frameDurationNs=${result[CaptureResult.SENSOR_FRAME_DURATION]} " +
                        "crop=${result[CaptureResult.SCALER_CROP_REGION]} $frame")
                }
                publish(frame)
            }
            if (finishing) return
            check(System.nanoTime() - lastFrame < 4_000_000_000L) { "No video capture result" }
            if (controls.value != previous) submit(recording)
        }

        suspend fun stop(tracks: Tracks, captureAudio: () -> Unit) {
            // stopRepeating returns before in-flight frames reach the encoder. Keep draining
            // until the callback for the final repeating sequence, including its Log results.
            try {
                camera.stopRepeating()
                val complete = withTimeoutOrNull(1500) {
                    while (completedSequence != lastSequence) {
                        poll(finishing = true)
                        tracks.drain()
                        captureAudio()
                        delay(4)
                    }
                    poll(finishing = true)
                    true
                }
                if (complete == null) Log.w(VERIFY, "Timed out waiting for video sequence $lastSequence")
            } catch (closed: IllegalStateException) {
                Log.w(VERIFY, "Video session closed", closed)
            } catch (closed: android.hardware.camera2.CameraAccessException) {
                Log.w(VERIFY, "Video camera unavailable", closed)
            }
        }
    }
}

/** Wait for both output formats and the first video sample. Only startup data needs copying. */
private class Tracks(
    video: MediaCodec, audio: MediaCodec, private val muxer: MediaMuxer,
    private val report: (MediaFormat, MediaFormat) -> Unit,
) {
    private class Track(val codec: MediaCodec) {
        var format: MediaFormat? = null
        var index = -1
        var eos = false
        val info = MediaCodec.BufferInfo()
    }
    private data class Packet(val track: Track, val buffer: ByteBuffer, val info: MediaCodec.BufferInfo)
    private val image = Track(video)
    private val sound = Track(audio)
    private val pending = ArrayList<Packet>()
    private var pendingBytes = 0
    private var baseUs: Long? = null
    var started = false
        private set
    val done get() = image.eos && sound.eos

    fun drain() {
        drain(image)
        drain(sound)
    }

    private fun drain(track: Track) {
        val codec = track.codec
        val info = track.info
        while (!track.eos) {
            val index = codec.dequeueOutputBuffer(info, 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val format = codec.outputFormat
                    Log.i(VERIFY, "Encoder MediaFormat $format")
                    check(!started) { "Encoder changed format mid-recording" }
                    track.format = format
                }
                index >= 0 -> try {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val bytes = checkNotNull(codec.getOutputBuffer(index))
                        if (started) write(track, bytes, info) else stage(track, bytes, info)
                    }
                    track.eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                } finally {
                    codec.releaseOutputBuffer(index, false)
                }
            }
        }
    }

    private fun stage(track: Track, bytes: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (track === image && baseUs == null) baseUs = info.presentationTimeUs
        pendingBytes += info.size
        check(pendingBytes <= 32 * 1024 * 1024 && pending.size < 512) { "Encoder startup buffer exceeded" }
        val copy = ByteBuffer.allocateDirect(info.size)
        copy.put(bytes)
        copy.flip()
        pending += Packet(track, copy, MediaCodec.BufferInfo().apply {
            set(0, info.size, info.presentationTimeUs, info.flags)
        })
        val video = image.format ?: return
        val audio = sound.format ?: return
        if (baseUs == null) return
        image.index = muxer.addTrack(video)
        sound.index = muxer.addTrack(audio)
        muxer.start()
        started = true
        report(video, audio)
        for (p in pending) write(p.track, p.buffer, p.info)
        pending.clear()
    }

    private fun write(track: Track, bytes: ByteBuffer, info: MediaCodec.BufferInfo) {
        info.presentationTimeUs -= checkNotNull(baseUs)
        if (info.presentationTimeUs >= 0) muxer.writeSampleData(track.index, bytes, info)
    }
}

/** Invalid takes never become gallery items. On Android 9 use an atomic same-directory rename. */
@Suppress("DEPRECATION")
private suspend fun publishVideo(
    context: Context, write: suspend (FileDescriptor, String) -> EncoderTelemetry,
): Pair<String, EncoderTelemetry> {
    val name = "IRIS_${System.currentTimeMillis()}_${UUID.randomUUID()}.mp4"
    val mime = "video/mp4"
    val folder = "${Environment.DIRECTORY_MOVIES}/Iris1"
    if (Build.VERSION.SDK_INT < 29) {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Iris1")
        check(dir.isDirectory || dir.mkdirs()) { "$folder unavailable" }
        val temp = File.createTempFile(".iris", ".part", dir)
        val destination = File(dir, name)
        try {
            val result = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_WRITE).use {
                write(it.fileDescriptor, name)
            }
            check(temp.renameTo(destination)) { "Cannot finalize $name" }
            MediaScannerConnection.scanFile(context, arrayOf(destination.path), arrayOf(mime), null)
            return destination.path to result
        } finally {
            if (temp.exists()) temp.delete()
        }
    }
    val resolver = context.contentResolver
    val entry = ContentValues().apply {
        put(MediaColumns.DISPLAY_NAME, name)
        put(MediaColumns.MIME_TYPE, mime)
        put(MediaColumns.RELATIVE_PATH, folder)
        put(MediaColumns.IS_PENDING, 1)
    }
    val uri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, entry))
    try {
        val result = checkNotNull(resolver.openFileDescriptor(uri, "rw")).use { write(it.fileDescriptor, name) }
        val done = ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }
        check(resolver.update(uri, done, null, null) == 1) { "Cannot publish $name" }
        return "$folder/$name" to result
    } catch (failure: Throwable) {
        runCatching { resolver.delete(uri, null, null) }.onFailure { failure.addSuppressed(it) }
        throw failure
    }
}
