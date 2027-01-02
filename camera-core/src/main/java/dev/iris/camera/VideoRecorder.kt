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
import android.os.PowerManager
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
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield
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
        var producers: Producers? = null
        val video = MediaCodec.createByCodecName(option.encoderName)
        var input: Surface? = null
        var writer: P010Writer? = null
        var render: RenderSession? = null
        val rotation = object : OrientationEventListener(context) {
            @Volatile var degrees: Int? = null
            override fun onOrientationChanged(orientation: Int) {
                if (orientation != ORIENTATION_UNKNOWN) degrees = ((orientation + 45) / 90 * 90) % 360
            }
        }
        try {
            val format = EncodedVideoProbe.toMediaFormat(settings)
            val requestedKeys = EncoderFormatAudit.auditedKeys.associateWith { key ->
                runCatching { format.getInteger(key) }.getOrNull()
            }.filterValues { it != null }.mapValues { it.value!! }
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
            val lastPreviewNs = AtomicLong()
            val plan = RenderPlan(
                surface, preview, context.previewRotationDegrees(), option, input,
                monitoring = { captures.monitoring }, onHistogram = captures.histogram, looks = { captures.looks },
                cleanTimestampOffsetNs = if (Build.VERSION.SDK_INT < 33) offsetNs else 0L,
                monotonicSource = realtime || (Build.VERSION.SDK_INT >= 33 && option.pipeline == VideoPipelineMode.CLEAN_GPU),
                videoZoom = { nowNs -> if (session.halMode) 1f else session.zoom.sample(nowNs) },
                onStats = { gpu ->
                    val ready = gpu.matchesOutput(option)
                    if (ready) lastPreviewNs.set(System.nanoTime())
                    session.update { it.copy(gpu = gpu, logAccepted = if (option.profile == ColorProfile.LOG)
                        ready else null) }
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
            // A camera result alone says nothing about the health of the preview or grade.
            val pipeline = Producers(map, preview, controls, render, { frame ->
                if (lastPreviewNs.get() != 0L) publish(frame)
            }, session)
            producers = pipeline
            pipeline.open(lens, option, offsetNs)
            if (rotation.canDetectOrientation()) rotation.enable()
            ProAudioEngine(context, settings.audio).use { mic ->
                pipeline.active.submit()
                val submittedNs = System.nanoTime()
                while (!session.requested) {
                    pipeline.active.updateHalZoom(System.nanoTime())
                    pipeline.active.poll()
                    check(System.nanoTime() - maxOf(submittedNs, lastPreviewNs.get()) < 5_000_000_000L) {
                        "Video renderer stopped producing frames"
                    }
                    mic.poll(null) { levels -> session.update { it.copy(levels = levels) } }
                    delay(6)
                }
                val angle = rotation.degrees ?: (360 - context.previewRotationDegrees()) % 360
                val orientation = ((preview.sensorOrientation ?: 0) +
                    (if (lens.facing == Facing.FRONT) -angle else angle) + 360) % 360
                try {
                    val clip = publishVideo(context) { fd, filename ->
                        pipeline.lock(angle, orientation, plan.cleanTimestampOffsetNs)
                        record(fd, filename, settings, session, pipeline, orientation, video, mic, requestedKeys)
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
                withContext(NonCancellable) { producers?.close() }
            } finally {
                try {
                    render?.close()
                } finally {
                    producers?.retired?.close()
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
        pipeline: Producers, orientation: Int, video: MediaCodec, mic: ProAudioEngine,
        requestedKeys: Map<String, Int>,
    ): EncoderTelemetry {
        val aac = mic.encoder()
        val option = settings.option
        val powerManager = if (Build.VERSION.SDK_INT >= 29) context.getSystemService(PowerManager::class.java) else null
        var verified = false
        try {
            val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                muxer.setOrientationHint(orientation)
                val tracks = Tracks(video, aac, muxer, requestedKeys) { v, a ->
                    val output = EncodedVideoInspection.telemetry(v, a, option.profile == ColorProfile.LOG)
                    session.update { it.copy(actual = output) }
                }
                pipeline.active.submit(recording = true)
                pipeline.render.beginRecording()
                val start = System.nanoTime()
                var lastThermalNs = 0L
                var lastThermalStatus: Int? = null
                Log.i(VERIFY, "Recording file=$filename rotation=$orientation")
                // The microphone reader continues through slow video frames. Interleave AAC
                // output draining whenever input queues fill so the reader never saturates.
                fun captureAudio(endUs: Long = Long.MAX_VALUE, reportLevels: Boolean = true) {
                    val deadlineNs = System.nanoTime() + if (mic.backlogged) 20_000_000L else 8_000_000L
                    val maxBatches = if (mic.backlogged) 48 else 12
                    var retries = 0
                    var batch = 0
                    while (batch < maxBatches) {
                        if (batch > 0) {
                            if (mic.capturedUntilUs >= endUs || System.nanoTime() >= deadlineNs) return
                        }
                        val more = mic.poll(aac) { levels ->
                            if (reportLevels) session.update {
                                it.copy(levels = levels, elapsedMs = (System.nanoTime() - start) / 1_000_000)
                            }
                        }
                        if (!more) {
                            // If PCM blocks are still queued, AAC input is likely full: drain output and retry.
                            if (mic.backlogged && retries < 3) {
                                retries++
                                tracks.drainAudioOnly()
                                continue
                            }
                            return
                        }
                        retries = 0
                        batch++
                    }
                }
                fun pump() {
                    captureAudio()
                    tracks.drain()
                }
                try {
                    while (!session.stopping && currentCoroutineContext().isActive) {
                        val next = if (tracks.started) session.takeLens() else null
                        if (next != null) {
                            // Keep draining the one AAC/video pair while the HAL closes and reopens.
                            withContext(NonCancellable) {
                                val swap = async(Dispatchers.IO) { pipeline.switch(next, start) }
                                while (!swap.isCompleted) {
                                    pump()
                                    if (mic.backlogged) yield() else delay(3)
                                }
                                swap.await()
                            }
                            if (pipeline.current == null) break
                        }
                        pipeline.active.updateHalZoom(System.nanoTime())
                        pipeline.active.poll()
                        pump()
                        val nowNs = System.nanoTime()
                        if (powerManager != null && Build.VERSION.SDK_INT >= 29 &&
                            (lastThermalNs == 0L || nowNs - lastThermalNs >= 1_000_000_000L)
                        ) {
                            lastThermalNs = nowNs
                            val thermal = powerManager.currentThermalStatus
                            if (thermal != lastThermalStatus) {
                                lastThermalStatus = thermal
                                Log.i(VERIFY, "Thermal status=$thermal file=$filename")
                                session.update { it.copy(thermalStatus = thermal) }
                            }
                        }
                        val elapsed = (nowNs - start) / 1_000_000
                        check(elapsed < 5000 || tracks.started) { "No encoded samples" }
                        if (mic.backlogged) yield() else delay(4)
                    }
                } catch (_: CancellationException) {
                    // Activity pause / surface loss. Finalize the current take before releasing the camera.
                }
                withContext(NonCancellable) {
                    session.stop()
                    pipeline.current?.stop(tracks) { captureAudio(reportLevels = false) }
                    // Keep freeing codec buffers while EGL finishes the last queued swap.
                    val gpu = coroutineScope {
                        val final = async(Dispatchers.IO) { pipeline.render.endRecording() }
                        while (!final.isCompleted) {
                            captureAudio(reportLevels = false)
                            tracks.drain()
                            delay(2)
                        }
                        final.await()
                    }
                    Log.i(VERIFY, "GPU final file=$filename $gpu pairingDrops=${pipeline.current?.raw?.dropped ?: 0}")
                    check(gpu.matchesOutput(option) && gpu.submitted > 0 &&
                        gpu.baked == captures.looks.bakeFor(option.profile)) { "GPU output unconfirmed" }
                    verified = gpu.profile == ColorProfile.LOG
                    tracks.drain()
                    // Camera timestamps describe exposure, while PCM arrives after the HAL buffer delay.
                    val endUs = pipeline.render.lastEncodedNs / 1000 + 1_000_000L / option.fps
                    withTimeoutOrNull(5000) {
                        while (mic.capturedUntilUs < endUs) {
                            captureAudio(endUs, reportLevels = false)
                            tracks.drain()
                            if (mic.backlogged) yield() else delay(2)
                        }
                    }
                    Log.i(VERIFY, "Audio tail deltaUs=${mic.capturedUntilUs - endUs}")
                    video.signalEndOfInputStream()
                    val deadline = System.nanoTime() + 5_000_000_000L
                    while (!mic.finish(aac)) {
                        check(System.nanoTime() < deadline) { "AAC finish stalled" }
                        tracks.drain()
                        delay(2)
                    }
                    while (!tracks.done) {
                        check(System.nanoTime() < deadline) { "Encoder EOS timeout" }
                        tracks.drain()
                        if (!tracks.done) delay(4)
                    }
                    check(tracks.started) { "No muxable samples" }
                    Log.i(VERIFY, "Encoder summary file=$filename ${tracks.summary()}")
                    tracks.endVideo(option.fps)
                    muxer.stop()
                }
            } finally {
                muxer.release()
            }
        } finally {
            session.update { it.copy(thermalStatus = null) }
            aac.release()
        }
        fd.sync()
        return EncodedVideoInspection.inspect(fd, filename, settings, verified, orientation)
    }

    /** A camera owner lives for one input. The recorder, EGL context and sound clock outlive it. */
    private inner class Producers(
        val map: LensCapabilityMap, val preview: PreviewSpec, val controls: StateFlow<ManualControls>,
        val render: RenderSession, val publish: (CameraTelemetry) -> Unit, val session: VideoSession,
    ) {
        var current: VideoRequests? = null
        val active get() = checkNotNull(current)
        var retired: RawVideoInput? = null
        private var angle = 0
        private var track = 0

        fun lock(device: Int, orientation: Int, offset: Long) {
            angle = device
            track = orientation
            if (active.option.route.sensorOrientation != null)
                render.changeInput(active.option, active.lens.facing, device, orientation, offset)
        }

        suspend fun close() {
            val old = current ?: return
            current = null
            retired = old.raw
            old.owner.close(old.device.id)
        }

        @SuppressLint("MissingPermission")
        suspend fun open(lens: LensCapabilities, option: VideoOption, initialOffset: Long? = null) {
            val route = option.route
            val bound = (route as? LensRoute.LogicalPhysicalSurface)?.physicalId
            val sensor = manager.getCameraCharacteristics(bound ?: route.cameraId)
            val realtime = sensor[Keys.SENSOR_INFO_TIMESTAMP_SOURCE] == Keys.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
            val offset = initialOffset ?: if (realtime) System.nanoTime() - SystemClock.elapsedRealtimeNanos() else 0L
            if (initialOffset == null) {
                render.changeInput(option, lens.facing, angle, track, if (Build.VERSION.SDK_INT < 33) offset else 0L)
                retired?.close()
                retired = null
            }
            val owner = CameraPreview.Owner()
            val raw = if (option.pipeline == VideoPipelineMode.RAW_ISP)
                RawVideoInput(option.inputSize, sensor, offset, render) else null
            var opening = false
            try {
                val target = raw?.surface ?: checkNotNull(render.cameraSurface)
                currentCoroutineContext().ensureActive()
                manager.openCamera(route.cameraId, executor, owner.deviceCallback)
                opening = true
                val device = withTimeoutOrNull(5000) { owner.opened.await() } ?: error("Video open timed out")
                val camera = configure(owner, device, option, target)
                current = requests(owner, device, camera, target, raw, lens, option)
            } catch (e: Throwable) {
                withContext(NonCancellable) { if (opening) owner.close(route.cameraId) }
                raw?.close()
                throw e
            }
        }

        private fun requests(owner: CameraPreview.Owner, device: CameraDevice, camera: CameraCaptureSession,
                             target: Surface, raw: RawVideoInput?, lens: LensCapabilities, option: VideoOption) =
            VideoRequests(owner, device, camera, target, render, raw, map, lens,
                preview.copy(sensorOrientation = option.route.sensorOrientation, facing = lens.facing),
                option, controls, session, publish)

        suspend fun switch(next: LensCapabilities, start: Long) {
            val old = active
            if (next.key == old.lens.key) return session.settle()
            val label = "${old.lens.key} -> ${next.key}"
            val options = next.producers(old.option)
            val candidates = options.map { next.forVideo(it, map) to it } + (old.lens to old.option)
            for ((lens, option) in candidates) {
                val previous = current
                val zoom = previous?.option?.canZoomTo(option) == true
                val path = if (zoom) "zoom" else "swap"
                try {
                    Log.i(VERIFY, "Lens switch $label elapsedMs=${(System.nanoTime()-start)/1_000_000} " +
                        "path=$path target=${lens.key} ratio=${(option.route as? LensRoute.LogicalZoomRatio)?.ratio}")
                    if (zoom) {
                        current = requests(previous.owner, previous.device, previous.camera, previous.target,
                            null, lens, option)
                    } else {
                        close()
                        open(lens, option)
                    }
                    val producer = active
                    val before = render.lastEncodedNs
                    producer.submit(recording = true)
                    val confirmed = withTimeoutOrNull(if (zoom) 700L else 2600L) {
                        while (producer.confirmation == null || producer.firstDeltaUs == null || render.lastEncodedNs <= before) {
                            producer.poll(probing = true)
                            delay(4)
                        }
                        producer.confirmation
                    } ?: error("Physical lens unconfirmed")
                    session.confirmLens(old.lens.key, lens, option)
                    publish(confirmed)
                    val recovered = lens.key == old.lens.key
                    session.settle(if (recovered) "Lens unavailable · previous lens restored" else null)
                    Log.i(VERIFY, "Lens confirmed $label path=$path restored=$recovered elapsedMs=${(System.nanoTime()-start)/1_000_000} " +
                        "activePhysicalId=${confirmed.activePhysicalId} outputPhysicalId=${confirmed.outputPhysicalId} " +
                        "openedId=${confirmed.openedId} zoom=${confirmed.zoomRatio} deltaUs=${producer.firstDeltaUs}")
                    return
                } catch (e: Exception) {
                    Log.w(VERIFY, "Lens switch $label path=$path failed $e")
                }
            }
            close()
            session.settle("Camera unavailable · saving take")
            session.stop()
        }
    }

    private class RequestTag(val owner: Any, val revision: Long, val recording: Boolean)

    private inner class VideoRequests(
        val owner: CameraPreview.Owner, val device: CameraDevice,
        val camera: CameraCaptureSession, val target: Surface,
        val render: RenderSession, val raw: RawVideoInput?,
        private val map: LensCapabilityMap, val lens: LensCapabilities, spec: PreviewSpec,
        val option: VideoOption, private val controls: StateFlow<ManualControls>,
        private val session: VideoSession,
        private val publish: (CameraTelemetry) -> Unit,
    ) {
        private val identity = Any()
        private val baseline = render.lastEncodedNs
        var firstDeltaUs: Long? = null
        var confirmation: CameraTelemetry? = null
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
        private var previousRaw: ManualControls? = null
        private var recording = false
        private var recordLockAe = false
        private var recordLockAf = false
        private var recordLockAwb = false
        private var mismatchSince = 0L
        private var lastFrame = System.nanoTime()
        private var lastHalZoomNs = 0L
        private var appliedHalZoom: Float? = null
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

        private val halZoomSupported = Build.VERSION.SDK_INT >= 30 &&
            option.pipeline == VideoPipelineMode.CLEAN_GPU &&
            route is LensRoute.LogicalZoomRatio &&
            lens.zoomRatioRange != null

        /** Smoothly ramp CONTROL_ZOOM_RATIO inside the single open logical multi-camera session. */
        fun updateHalZoom(nowNs: Long) {
            if (!halZoomSupported || !session.halMode) return
            val range = lens.zoomRatioRange ?: return
            if (nowNs - lastHalZoomNs < 28_000_000L) return // cap HAL updates at ~35 Hz
            val next = session.zoom.sample(nowNs).coerceIn(range.start, range.endInclusive)
            val prev = appliedHalZoom
            if (prev != null && kotlin.math.abs(next - prev) < 0.002f) return
            lastHalZoomNs = nowNs
            appliedHalZoom = next
            submit(recording = this.recording)
        }

        fun submit(recording: Boolean = false) {
            val requestedBase = controls.value
            if (recording && !this.recording) {
                recordLockAe = captures.lockAeOnRecord && lens.supportsAeLock && !requestedBase.manualExposure
                recordLockAf = captures.lockAfOnRecord && lens.supportsAfLock && requestedBase.focusDistance == null
                recordLockAwb = captures.lockAwbOnRecord && lens.supportsAwbLock && requestedBase.whiteBalance == null
                if (recordLockAe || recordLockAf || recordLockAwb) {
                    Log.i(VERIFY, "Record locks applied ae=$recordLockAe af=$recordLockAf awb=$recordLockAwb")
                }
            } else if (!recording && this.recording) {
                recordLockAe = false
                recordLockAf = false
                recordLockAwb = false
            } else if (recording && previousRaw != null) {
                // Honor explicit user overrides mid-take so live controls always win.
                val prev = previousRaw!!
                if (requestedBase.aeLocked != prev.aeLocked || requestedBase.manualExposure) recordLockAe = false
                if (requestedBase.afLocked != prev.afLocked || requestedBase.focusDistance != null) recordLockAf = false
                if (requestedBase.whiteBalance != null) recordLockAwb = false
            }
            val effectiveControls = if (recording) {
                requestedBase.copy(
                    aeLocked = requestedBase.aeLocked || (recordLockAe && !requestedBase.manualExposure),
                    afLocked = requestedBase.afLocked || (recordLockAf && requestedBase.focusDistance == null),
                )
            } else requestedBase
            val next = Manual3AMath.clamp(effectiveControls.copy(meteringPoint = effectiveControls.meteringPoint.takeIf { confirmation != null }), lens)
            val requestedStab = captures.videoStabilization.takeIf { it in lens.stabilizationModes }
                ?: VideoStabilizationMode.OFF
            fun request(value: ManualControls): CaptureRequest.Builder? {
                val b = manual.builder(device, CameraDevice.TEMPLATE_RECORD, value)
                b.addTarget(target)
                if (route is LensRoute.LogicalZoomRatio && Build.VERSION.SDK_INT >= 30) {
                    val ratio = if (halZoomSupported && session.halMode) {
                        val range = lens.zoomRatioRange
                        val live = appliedHalZoom ?: session.zoom.target
                        if (range != null) live.coerceIn(range.start, range.endInclusive) else route.ratio
                    } else route.ratio
                    b.set(CaptureRequest.CONTROL_ZOOM_RATIO, ratio)
                }
                if (!manual.apply(b, value)) return null
                // The FPS range can be a session parameter. Keep it stable across
                // AE transitions; AE_OFF uses the explicit sensor frame duration.
                b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(option.aeRange.first, option.aeRange.last))
                if (recording && recordLockAwb && value.whiteBalance == null && lens.supportsAwbLock) {
                    b.set(CaptureRequest.CONTROL_AWB_LOCK, true)
                } else if (lens.supportsAwbLock && CaptureRequest.CONTROL_AWB_LOCK in keys) {
                    b.set(CaptureRequest.CONTROL_AWB_LOCK, false)
                }
                if (CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE in keys) {
                    val eisMode = if (requestedStab == VideoStabilizationMode.EIS) {
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                    } else {
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
                    }
                    b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, eisMode)
                }
                if (CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE in keys) {
                    // Disable OIS when EIS is active to avoid fighting stabilization loops (MereFrame en1.c pattern).
                    val oisMode = if (requestedStab == VideoStabilizationMode.OIS) {
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                    } else {
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
                    }
                    b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, oisMode)
                }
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
            builder.setTag(RequestTag(identity, ++revision, recording))
            lastSequence = camera.setSingleRepeatingRequest(builder.build(), executor, callback)
            for (trigger in manual.triggers(previous, applied)) {
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, trigger)
                camera.captureSingleRequest(builder.build(), executor, callback)
            }
            previous = applied
            previousRaw = requestedBase
            this.recording = recording
        }

        fun poll(finishing: Boolean = false, probing: Boolean = false) {
            val pts = render.lastEncodedNs
            if (firstDeltaUs == null && pts > baseline) firstDeltaUs = (pts - baseline) / 1000
            render.checkHealth()
            while (true) {
                val pending = owner.results.tryReceive()
                pending.exceptionOrNull()?.let { throw it }
                val result = pending.getOrNull() ?: break
                val tag = result.request.tag as? RequestTag ?: continue
                if (tag.owner !== identity) continue
                lastFrame = System.nanoTime()
                val child = result.physicalResult(route)
                val frame = result.telemetry(device.id, route, map, child)
                manual.observe(child ?: result, frame.capture, frame.confirms(lens, route))
                if (frame.confirms(lens, route) || (halZoomSupported && session.halMode)) {
                    confirmation = frame
                    mismatchSince = 0L
                } else if (route is LensRoute.LogicalZoomRatio) {
                    confirmation = null
                    if (mismatchSince == 0L) {
                        mismatchSince = lastFrame
                        Log.w(VERIFY, "Zoom mismatch requested=${lens.key} actual=$frame")
                    }
                    if (!recording && lastFrame - mismatchSince > 500_000_000L &&
                        lens.video.options.any { it.route is LensRoute.LogicalPhysicalSurface &&
                            it.pipeline == option.pipeline && it.profile == option.profile &&
                            it.fps == option.fps && it.size == option.size }) {
                        error("Logical camera substituted a different sensor, retry bound output")
                    }
                }
                val metadata = if (bound != null) child ?: result else result
                raw?.result(metadata)
                val sequence = tag.revision
                if (sequence > reported) {
                    reported = sequence
                    val reqStab = captures.videoStabilization.takeIf { it in lens.stabilizationModes }
                        ?: VideoStabilizationMode.OFF
                    Log.i(VERIFY, "Video TotalCaptureResult revision=$sequence frame=${result.frameNumber} " +
                        "recording=${tag.recording} bound=$bound requestedFps=${option.fps} " +
                        "pipeline=${option.pipeline} requestedEdge=$edge requestedNoise=$noise " +
                        "requestedStab=$reqStab ois=${metadata[CaptureResult.LENS_OPTICAL_STABILIZATION_MODE]} " +
                        "eis=${metadata[CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE]} " +
                        "awbLock=${metadata[CaptureResult.CONTROL_AWB_LOCK]} " +
                        "edge=${metadata[CaptureResult.EDGE_MODE]} noise=${metadata[CaptureResult.NOISE_REDUCTION_MODE]} " +
                        "fpsRange=${result[CaptureResult.CONTROL_AE_TARGET_FPS_RANGE]} " +
                        "frameDurationNs=${result[CaptureResult.SENSOR_FRAME_DURATION]} " +
                        "crop=${result[CaptureResult.SCALER_CROP_REGION]} $frame")
                }
                if (!probing) publish(frame)
            }
            raw?.poll()
            if (finishing || probing) return
            check(System.nanoTime() - lastFrame < 4_000_000_000L) { "No video capture result" }
            if (controls.value != previousRaw) submit(recording)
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
    private val requestedVideoKeys: Map<String, Int>,
    private val report: (MediaFormat, MediaFormat) -> Unit,
) {
    private class Track(val name: String, val codec: MediaCodec) {
        var format: MediaFormat? = null
        var index = -1
        var eos = false
        var bytes = 0L
        val timing = TrackTiming()
        val info = MediaCodec.BufferInfo()
    }
    private data class Packet(val track: Track, val buffer: ByteBuffer, val info: MediaCodec.BufferInfo)
    private val image = Track("video", video)
    private val sound = Track("audio", audio)
    private val pending = ArrayList<Packet>()
    private var pendingBytes = 0
    private var baseUs: Long? = null
    private var lastVideoUs = -1L
    var started = false
        private set
    val done get() = image.eos && sound.eos

    fun drain() {
        drain(image)
        drain(sound)
    }

    fun drainAudioOnly() {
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
                    if (track === image) {
                        val actualKeys = EncoderFormatAudit.auditedKeys.associateWith { key ->
                            runCatching { format.getInteger(key) }.getOrNull()
                        }.filterValues { it != null }.mapValues { it.value!! }
                        val mismatches = EncoderFormatAudit.diff(requestedVideoKeys, actualKeys)
                        Log.i(VERIFY, "Encoder negotiation ${EncoderFormatAudit.format(mismatches)}")
                    }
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
        val ptsUs = info.presentationTimeUs - checkNotNull(baseUs)
        if (!track.timing.accept(ptsUs)) {
            val dropped = track.timing.regressions + track.timing.droppedNegative
            if (dropped <= 3 || dropped % 30 == 0L) {
                Log.w(VERIFY, "Drop non-monotonic ${track.name} sample ptsUs=$ptsUs " +
                    "lastUs=${track.timing.lastUs} regressions=${track.timing.regressions} " +
                    "negative=${track.timing.droppedNegative}")
            }
            return
        }
        info.presentationTimeUs = ptsUs
        if (track === image) {
            lastVideoUs = ptsUs
            info.flags = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
        }
        muxer.writeSampleData(track.index, bytes, info)
        track.bytes += info.size
    }

    fun summary(): String = "video(${image.timing.summary()} bytes=${image.bytes}) " +
        "audio(${sound.timing.summary()} bytes=${sound.bytes}) pendingBytes=$pendingBytes"

    fun endVideo(fps: Int) {
        check(done && lastVideoUs >= 0)
        muxer.endVideoTrack(image.index, lastVideoUs + 1_000_000L / fps)
    }
}

/** MP4 otherwise repeats the previous timestamp gap as the duration of the final frame.
 * A stall or camera switch immediately before Stop must not extend the clip by that gap. */
internal fun MediaMuxer.endVideoTrack(index: Int, endUs: Long) {
    val end = MediaCodec.BufferInfo().apply { set(0, 0, endUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
    writeSampleData(index, ByteBuffer.allocateDirect(1), end)
    Log.i(VERIFY, "MP4 video endUs=$endUs")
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
