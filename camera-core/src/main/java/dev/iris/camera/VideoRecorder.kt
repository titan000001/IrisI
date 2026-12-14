package dev.iris.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics as Keys
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Log
import android.util.Range
import android.view.OrientationEventListener
import android.view.Surface
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Single recording owner. Camera callbacks only enqueue results. All codec and muxer calls are serialized. */
internal class VideoRecorder(
    private val context: Context, private val manager: CameraManager, private val captures: CaptureBridge,
) {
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
        var writer: P010Writer? = null
        var render: RenderSession? = null
        var raw: RawVideoInput? = null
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
                "profile=${option.profile} preview=${preview.size} pipeline=${option.pipeline} input=${option.inputSize}")
            video.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            input = video.createInputSurface()
            video.start()
            val physical = (option.route as? LensRoute.LogicalPhysicalSurface)?.physicalId
            val sensor = manager.getCameraCharacteristics(physical ?: option.route.cameraId)
            val realtime = sensor[Keys.SENSOR_INFO_TIMESTAMP_SOURCE] == Keys.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
            val offsetNs = if (realtime) System.nanoTime() - SystemClock.elapsedRealtimeNanos() else 0L
            val renderer = checkNotNull(captures.renderer)
            val plan = RenderPlan(
                surface, preview, context.previewRotationDegrees(), option, input,
                monitoring = { captures.monitoring }, onHistogram = captures.histogram, looks = { captures.looks },
                cleanTimestampOffsetNs = if (Build.VERSION.SDK_INT < 33) offsetNs else 0L,
                onStats = { gpu ->
                    session.update { it.copy(gpu = gpu, logAccepted = if (option.profile == ColorProfile.LOG)
                        gpu.profile == option.profile && gpu.pipeline == option.pipeline else null) }
                },
            )
            render = try {
                renderer.open(plan)
            } catch (failure: Exception) {
                if (Build.VERSION.SDK_INT < 33 || !option.main10) throw failure
                Log.w(VERIFY, "RGB10 surface rejected, negotiating P010: $failure")
                writer = P010Writer(input, option)
                renderer.open(plan.copy(encoder = null, p010 = writer))
            }
            if (option.pipeline == VideoPipelineMode.RAW_ISP) {
                raw = RawVideoInput(option.inputSize, sensor, offsetNs, render)
            }
            val target = raw?.surface ?: checkNotNull(render.cameraSurface)
            currentCoroutineContext().ensureActive()
            manager.openCamera(option.route.cameraId, executor, owner.deviceCallback)
            opening = true
            val device = withTimeoutOrNull(5000) { owner.opened.await() } ?: error("Video open timed out")
            val camera = configure(owner, device, option, target)
            if (rotation.canDetectOrientation()) rotation.enable()
            val pipeline = VideoRequests(owner, device, camera, target, render, raw, map, lens, preview,
                option, controls, publish)
            ProAudioEngine(context, settings.audio).use { mic ->
                pipeline.submit()
                while (!session.requested) {
                    pipeline.poll()
                    mic.poll(null) { levels -> session.update { it.copy(levels = levels) } }
                    delay(6)
                }
                val angle = rotation.degrees ?: (360 - context.previewRotationDegrees()) % 360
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
                try {
                    render?.close()
                } finally {
                    raw?.close()
                    writer?.close()
                    input?.release()
                    video.release()
                }
            }
        }
    }

    private suspend fun configure(
        owner: CameraPreview.Owner, device: CameraDevice, option: VideoOption,
        target: Surface,
    ): CameraCaptureSession {
        val output = OutputConfiguration(target).apply {
            (option.route as? LensRoute.LogicalPhysicalSurface)?.let { setPhysicalCameraId(it.physicalId) }
            if (Build.VERSION.SDK_INT >= 33) {
                setTimestampBase(if (option.pipeline == VideoPipelineMode.RAW_ISP)
                    OutputConfiguration.TIMESTAMP_BASE_SENSOR else OutputConfiguration.TIMESTAMP_BASE_MONOTONIC)
                if (option.hlgInput) setDynamicRangeProfile(DynamicRangeProfiles.HLG10)
            }
        }
        val configured = CompletableDeferred<CameraCaptureSession?>()
        owner.configuring.set(configured)
        device.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
            listOf(output), executor, owner.sessionCallback(configured)))
        return withTimeoutOrNull(5000) { configured.await() } ?: error("Camera rejected ${option.pipeline} input")
    }

    private suspend fun record(
        fd: FileDescriptor, filename: String, settings: VideoSettings, session: VideoSession,
        pipeline: VideoRequests, orientation: Int, video: MediaCodec, mic: ProAudioEngine,
    ): EncoderTelemetry {
        val aac = mic.encoder()
        val option = settings.option
        var verified = false
        try {
            val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                muxer.setOrientationHint(orientation)
                val tracks = Tracks(video, aac, muxer) { v, a ->
                    val output = EncodedVideoInspection.telemetry(v, a, option.profile == ColorProfile.LOG)
                    session.update { it.copy(actual = output) }
                }
                pipeline.submit(recording = true)
                pipeline.render.beginRecording()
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
                    // Keep freeing codec buffers while EGL finishes the last queued swap.
                    val gpu = coroutineScope {
                        val final = async(Dispatchers.IO) { pipeline.render.endRecording() }
                        while (!final.isCompleted) {
                            tracks.drain()
                            delay(2)
                        }
                        final.await()
                    }
                    Log.i(VERIFY, "GPU final file=$filename $gpu pairingDrops=${pipeline.raw?.dropped ?: 0}")
                    check(gpu.pipeline == option.pipeline && gpu.profile == option.profile && gpu.submitted > 0 &&
                        gpu.baked == captures.looks.bakeFor(option.profile)) { "GPU output unconfirmed" }
                    verified = gpu.profile == ColorProfile.LOG
                    tracks.drain()
                    // Camera timestamps describe exposure, while PCM arrives after the HAL buffer delay.
                    val endUs = gpu.lastTimestampNs / 1000 + 1_000_000L / option.fps
                    withTimeoutOrNull(500) {
                        while (mic.capturedUntilUs < endUs) {
                            mic.poll(aac) {}
                            tracks.drain()
                            delay(2)
                        }
                    }
                    Log.i(VERIFY, "Audio tail deltaUs=${mic.capturedUntilUs - endUs}")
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
        return EncodedVideoInspection.inspect(fd, filename, settings, verified, orientation)
    }

    private inner class VideoRequests(
        private val owner: CameraPreview.Owner, private val device: CameraDevice,
        private val camera: CameraCaptureSession, private val target: Surface,
        val render: RenderSession, val raw: RawVideoInput?,
        private val map: LensCapabilityMap, private val lens: LensCapabilities, spec: PreviewSpec,
        private val option: VideoOption, private val controls: StateFlow<ManualControls>,
        private val publish: (CameraTelemetry) -> Unit,
    ) {
        private val route = option.route
        private val bound = (route as? LensRoute.LogicalPhysicalSurface)?.physicalId
        private val manual = ManualRequests(lens, spec, lens.activeArray ?: map.activeArrays[route.cameraId],
            bound, map.capabilitiesById[route.cameraId], 1_000_000_000L / option.fps)
        private val capabilities = manager.getCameraCharacteristics(device.id)
        private val keys = capabilities.availableCaptureRequestKeys
        private val edge = CaptureRequest.EDGE_MODE_OFF.takeIf {
            CaptureRequest.EDGE_MODE in keys && capabilities[Keys.EDGE_AVAILABLE_EDGE_MODES]?.contains(it) == true
        }
        private val noise = listOf(CaptureRequest.NOISE_REDUCTION_MODE_OFF, CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL)
            .firstOrNull { CaptureRequest.NOISE_REDUCTION_MODE in keys &&
                capabilities[Keys.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES]?.contains(it) == true }
        private val shading = raw != null && CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE in keys &&
            capabilities[Keys.STATISTICS_INFO_AVAILABLE_LENS_SHADING_MAP_MODES]
                ?.contains(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE_ON) == true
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
                b.addTarget(target)
                if (route is LensRoute.LogicalZoomRatio && Build.VERSION.SDK_INT >= 30) {
                    b.set(CaptureRequest.CONTROL_ZOOM_RATIO, route.ratio)
                }
                if (!manual.apply(b, value)) return null
                if (!value.manualExposure) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    Range(option.aeRange.first, option.aeRange.last))
                edge?.let { b.set(CaptureRequest.EDGE_MODE, it) }
                noise?.let { b.set(CaptureRequest.NOISE_REDUCTION_MODE, it) }
                if (shading) b.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE,
                    CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE_ON)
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
            render.checkHealth()
            raw?.poll()
            while (true) {
                val pending = owner.results.tryReceive()
                pending.exceptionOrNull()?.let { throw it }
                val result = pending.getOrNull() ?: break
                lastFrame = System.nanoTime()
                val child = result.physicalResult(route)
                val frame = result.telemetry(device.id, route, map, child)
                manual.observe(child ?: result, frame.capture)
                val tag = result.request.tag as Pair<*, *>
                val metadata = if (bound != null) child ?: result else result
                raw?.result(metadata)
                val sequence = tag.first as Long
                if (sequence > reported) {
                    reported = sequence
                    Log.i(VERIFY, "Video TotalCaptureResult revision=$sequence frame=${result.frameNumber} " +
                        "recording=${tag.second} bound=$bound requestedFps=${option.fps} " +
                        "pipeline=${option.pipeline} requestedEdge=$edge requestedNoise=$noise " +
                        "edge=${metadata[CaptureResult.EDGE_MODE]} noise=${metadata[CaptureResult.NOISE_REDUCTION_MODE]} " +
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
            // until the callback for the final repeating sequence, including RAW metadata.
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
internal suspend fun publishVideo(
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
