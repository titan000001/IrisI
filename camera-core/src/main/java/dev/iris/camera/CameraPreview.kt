package dev.iris.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.util.Log
import android.view.Surface
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One owner per open. Callback objects and results never cross between sessions. */
internal class CameraPreview(
    private val manager: CameraManager,
    private val executor: Executor,
    private val context: Context,
    private val captures: CaptureBridge,
) {
    suspend fun stream(
        route: LensRoute,
        surface: Surface,
        map: LensCapabilityMap,
        lens: LensCapabilities,
        preview: PreviewSpec,
        controls: StateFlow<ManualControls>,
        publish: (CameraTelemetry) -> Unit,
    ) {
        val size = lens.rawPreviewSize
        if (size != null && captures.preferRawPreview && captures.renderer != null &&
            route !is LensRoute.LogicalZoomRatio && preview.sensorOrientation != null) {
            try {
                val id = (route as? LensRoute.LogicalPhysicalSurface)?.physicalId ?: route.cameraId
                val raw = RawPhotoPreview(size, manager.getCameraCharacteristics(id),
                    manager.getCameraCharacteristics(route.cameraId))
                return open(route, surface, map, lens, preview, controls, publish, raw)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (!surface.isValid) throw error
                Log.w(VERIFY, "RAW photo preview unavailable key=" + lens.key + ", using device preview", error)
            }
        }
        open(route, surface, map, lens, preview, controls, publish, null)
    }

    @SuppressLint("MissingPermission") // MainActivity gates Start on the runtime CAMERA grant.
    private suspend fun open(
        route: LensRoute, surface: Surface, map: LensCapabilityMap, lens: LensCapabilities,
        preview: PreviewSpec, controls: StateFlow<ManualControls>, publish: (CameraTelemetry) -> Unit,
        rawView: RawPhotoPreview?,
    ) {
        check(surface.isValid) { "Preview surface destroyed before open" }
        val owner = Owner()
        var render: RenderSession? = null
        manager.openCamera(route.cameraId, executor, owner.deviceCallback)
        try {
            val device = withTimeoutOrNull(OPEN_MS) { owner.opened.await() } ?: error("Camera open timed out")
            currentCoroutineContext().ensureActive()
            check(surface.isValid) { "Preview surface destroyed during open" }
            render = captures.renderer?.open(RenderPlan(surface, preview, context.previewRotationDegrees(),
                monitoring = { captures.monitoring }, onHistogram = captures.histogram, looks = { captures.looks },
                photoRawSize = rawView?.size, onStats = { stats -> rawView?.displayed(stats) }))
            if (rawView != null) rawView.renderer = requireNotNull(render)
            val output = render?.cameraSurface ?: surface
            val session = configure(owner, device, output, route, lens, preview, rawView)
            val stills = owner.stills
            val target = stills?.previewTarget ?: output
            currentCoroutineContext().ensureActive()
            val callback = object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult,
                ) {
                    stills?.previewResult(result)
                    owner.results.trySend(result)
                }
            }
            // A physical route reports the child sensor's active array. The logical
            // parent array is only a fallback for metadata-limited routes.
            val requests = ManualRequests(lens, preview, lens.activeArray ?: map.activeArrays[route.cameraId],
                (route as? LensRoute.LogicalPhysicalSurface)?.physicalId, map.capabilitiesById[route.cameraId])
            var applied: ManualControls? = null
            var revision = 0L
            var timeoutMs = FRAME_MS
            val previewLock = Any()
            var paused = false
            lateinit var repeating: CaptureRequest
            fun submit(next: ManualControls): Boolean = synchronized(previewLock) {
                // Old preview callbacks can still arrive after stopRepeating().
                if (paused) return false
                // Rebuild from the template to remove stale gains, regions and sensor keys on AUTO.
                val builder = requests.builder(device, CameraDevice.TEMPLATE_PREVIEW, next).apply {
                    addTarget(target)
                    rawView?.configure(this)
                    if (route is LensRoute.LogicalZoomRatio && Build.VERSION.SDK_INT >= 30) {
                        set(CaptureRequest.CONTROL_ZOOM_RATIO, route.ratio)
                    }
                }
                if (!requests.apply(builder, next)) return false
                builder.setTag(++revision)
                val repeat = builder.build()
                val triggers = requests.triggers(applied, next)
                session.setSingleRepeatingRequest(repeat, executor, callback)
                repeating = repeat
                // Triggers are edges. They must never be part of the repeating request.
                for (trigger in triggers) {
                    builder.set(CaptureRequest.CONTROL_AF_TRIGGER, trigger)
                    session.captureSingleRequest(builder.build(), executor, callback)
                }
                val exposureNs = repeat[CaptureRequest.SENSOR_EXPOSURE_TIME]
                timeoutMs = FRAME_MS + (exposureNs ?: 0L) / 1_000_000L
                applied = next
                Log.i(VERIFY, "Submit key=${lens.key} revision=$revision $next " +
                    "sensorIso=${repeat[CaptureRequest.SENSOR_SENSITIVITY]} exposureNs=$exposureNs afTriggers=$triggers")
                true
            }

            // A partial manual exposure on a new lens needs an actual frame from that lens first.
            if (!submit(controls.value)) check(submit(ManualControls()))
            stills?.start(session, requests, controls, executor,
                pausePreview = {
                    synchronized(previewLock) {
                        session.stopRepeating()
                        paused = true
                    }
                },
                resumePreview = {
                    synchronized(previewLock) {
                        if (paused) {
                            paused = false
                            try {
                                session.setSingleRepeatingRequest(repeating, executor, callback)
                                Log.i(VERIFY, "Preview resumed key=${lens.key} revision=${repeating.tag}")
                            } catch (e: Exception) {
                                Log.e(VERIFY, "Cannot restore repeating preview", e)
                                owner.results.close(e)
                            }
                        }
                    }
                })
            var lastDisplayedStill = stills?.lastFrameNumber
            var previous: CameraTelemetry? = null
            var lastReported = 0L
            var firstTimestamp: Long? = null
            var sampled = false
            while (true) {
                // A real long integration can temporarily block this sensor's preview.
                // The shutter may have fired after the first timeout was scheduled.
                var lastStill = stills?.lastFrameNumber
                var result = withTimeoutOrNull(timeoutMs) { owner.results.receive() }
                var extended = false
                while (result == null) {
                    // Still capture can temporarily own the only RAW surface. While frames advance,
                    // the absence of a repeating callback does not indicate a stalled camera.
                    val current = stills?.lastFrameNumber
                    check(current != lastStill || (!extended && stills?.inFlight == true)) {
                        "No preview or still capture result"
                    }
                    lastStill = current
                    extended = true
                    val allowanceMs = if (stills?.inFlight == true)
                        RawCaptureLifecycle.timeoutMs(lens.exposureTimeRangeNs?.last ?: 0L) else 0L
                    result = withTimeoutOrNull(FRAME_MS + allowanceMs) { owner.results.receive() }
                }
                if (rawView == null) render?.checkHealth()
                else {
                    // A long exposure or burst may span multiple timeout windows. Give the
                    // repeating request time to replenish the view after the last still.
                    val completed = stills?.lastFrameNumber
                    val capturing = stills?.inFlight == true || completed != lastDisplayedStill
                    lastDisplayedStill = completed
                    if (!rawView.ready(capturing)) continue
                }
                val physical = result.physicalResult(route)
                val frame = result.telemetry(device.id, route, map, physical).copy(
                    photoPreview = if (rawView != null) PhotoPreviewSource.SENSOR_RAW else PhotoPreviewSource.DEVICE)
                requests.observe(physical ?: result, frame.capture, frame.confirms(lens, route))
                val tag = result.request.tag as Long
                val timestamp = result[CaptureResult.SENSOR_TIMESTAMP]
                if (firstTimestamp == null) firstTimestamp = timestamp
                val event = when {
                    tag > lastReported -> "First TotalCaptureResult"
                    previous?.activePhysicalId != frame.activePhysicalId ||
                        previous?.outputPhysicalId != frame.outputPhysicalId -> "Physical camera changed"
                    previous?.capture?.aeLocked != frame.capture.aeLocked ||
                        previous?.capture?.afLocked != frame.capture.afLocked -> "Lock state changed"
                    !sampled && timestamp != null && timestamp - (firstTimestamp ?: timestamp) >= 1_000_000_000L -> {
                        sampled = true
                        "Live TotalCaptureResult"
                    }
                    else -> null
                }
                if (event != null) {
                    lastReported = maxOf(lastReported, tag)
                    Log.i(VERIFY, "$event revision=$tag frame=${result.frameNumber} timestampNs=$timestamp " +
                        "boundOutput=${(route as? LensRoute.LogicalPhysicalSurface)?.physicalId} " +
                        "requestedZoom=${(route as? LensRoute.LogicalZoomRatio)?.ratio} $frame")
                }
                if (previous != frame) publish(frame)
                previous = frame
                // Coalesce dial motion at camera cadence without reopening the device.
                val next = controls.value
                if (next != applied) submit(next)
            }
        } finally {
            withContext(NonCancellable) {
                try { owner.close(route.cameraId) } finally { render?.close() }
            }
        }
    }

    /** An advertised output size does not guarantee a particular multi-stream combination. */
    private suspend fun configure(
        owner: Owner, device: CameraDevice, surface: Surface, route: LensRoute,
        lens: LensCapabilities, preview: PreviewSpec, rawView: RawPhotoPreview?,
    ): CameraCaptureSession {
        val preferred = if (captures.canWriteDng(lens.key, route)) captures.preferredCapture.mode
            else CaptureMode.CLEAN_JPEG
        val plans = lens.stillStreamPlans(preferred)
        // Never sacrifice a still format to get RAW live view. Retry the normal
        // device combination if the full advertised set cannot be configured.
        for ((raw, jpeg) in if (rawView != null) plans.take(1) else plans) {
            currentCoroutineContext().ensureActive()
            check(surface.isValid) { "Preview surface lost" }
            val output = if (rawView != null) null else OutputConfiguration(surface).apply {
                if (route is LensRoute.LogicalPhysicalSurface) setPhysicalCameraId(route.physicalId)
            }
            try {
                val stills = if (raw || jpeg) StillSession(context, manager, route, lens, preview,
                    surface, captures, raw, jpeg, rawView) else null
                owner.stills = stills
                val extras = stills?.outputs.orEmpty()
                if (stills != null && extras.isEmpty()) continue
                if (rawView != null) check(raw && extras.size == (if (jpeg) 2 else 1)) { "Missing still reader" }
                val configured = CompletableDeferred<CameraCaptureSession?>()
                owner.configuring.set(configured)
                device.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                    listOfNotNull(output) + extras, executor, owner.sessionCallback(configured)))
                val attempt = withTimeoutOrNull(OPEN_MS) { Result.success(configured.await()) }
                    ?: error("Camera configuration timed out")
                val session = attempt.getOrThrow()
                if (session != null) {
                    Log.i(VERIFY, "Configured key=${lens.key} preview=${preview.size} stillStreams=${extras.size}")
                    return session
                }
                Log.w(VERIFY, "Rejected stream combination raw=$raw jpeg=$jpeg")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (invalid: IllegalArgumentException) {
                if (!raw && !jpeg) throw invalid
                Log.w(VERIFY, "Unsupported still configuration raw=$raw jpeg=$jpeg", invalid)
            } finally {
                if (owner.session.get() == null) {
                    owner.stills?.close()
                    owner.stills = null
                }
            }
        }
        error("No supported preview session")
    }

    internal class Owner {
        var stills: StillSession? = null
        val opened = CompletableDeferred<CameraDevice>()
        val configuring = AtomicReference<CompletableDeferred<CameraCaptureSession?>>()
        val results = Channel<TotalCaptureResult>(capacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        private val closed = CompletableDeferred<Unit>()
        private val stopping = AtomicBoolean()
        private val device = AtomicReference<CameraDevice>()
        val session = AtomicReference<CameraCaptureSession>()

        private fun fail(reason: String) {
            val error = IllegalStateException(reason)
            opened.completeExceptionally(error)
            configuring.get()?.completeExceptionally(error)
            results.close(error)
        }

        val deviceCallback = object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                device.set(camera)
                if (stopping.get() || !opened.complete(camera)) camera.close()
            }

            override fun onDisconnected(camera: CameraDevice) {
                fail("Camera ${camera.id} disconnected")
                camera.close()
            }

            override fun onError(camera: CameraDevice, error: Int) {
                fail("Camera ${camera.id} error $error")
                camera.close()
            }

            override fun onClosed(camera: CameraDevice) {
                closed.complete(Unit)
                fail("Camera closed")
            }
        }

        fun sessionCallback(configured: CompletableDeferred<CameraCaptureSession?>) =
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(value: CameraCaptureSession) {
                    session.set(value)
                    if (stopping.get() || !configured.complete(value)) value.close()
                }

                override fun onConfigureFailed(value: CameraCaptureSession) {
                    value.close()
                    configured.complete(null)
                }
            }

        suspend fun close(id: String) {
            stopping.set(true)
            results.cancel()
            // close() stops repeating. A pending onOpened/onConfigured closes itself above.
            try {
                session.getAndSet(null)?.close()
            } finally {
                try {
                    stills?.close()
                } finally {
                    device.getAndSet(null)?.close()
                }
            }
            if (withTimeoutOrNull(OPEN_MS) { closed.await() } == null) {
                Log.w(VERIFY, "Timed out waiting for onClosed id=$id")
            }
            // The holder owns the Surface. This owner never acquires or releases a separate copy.
        }
    }

    private companion object {
        const val OPEN_MS = 5_000L
        const val FRAME_MS = 4_000L
    }
}

@Suppress("DEPRECATION") // API 28–30 exposes physicalCameraResults.
internal fun TotalCaptureResult.physicalResult(route: LensRoute): CaptureResult? {
    val id = (route as? LensRoute.LogicalPhysicalSurface)?.physicalId
        ?: if (Build.VERSION.SDK_INT >= 29) get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID) else null
    if (id == null) return null
    return if (Build.VERSION.SDK_INT >= 31) physicalCameraTotalResults[id] else physicalCameraResults[id]
}

internal fun TotalCaptureResult.telemetry(
    openedId: String, route: LensRoute, map: LensCapabilityMap, physical: CaptureResult?,
): CameraTelemetry {
    val activeId = if (Build.VERSION.SDK_INT >= 29) get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID) else null
    val boundId = (route as? LensRoute.LogicalPhysicalSurface)?.physicalId
    // The opened ID belongs to CameraDevice and active array belongs to CameraCharacteristics.
    // Never substitute a requested lens or zoom for a missing capture result.
    val outputId = boundId?.takeIf { physical != null }
    val sensorId = outputId ?: activeId ?: openedId.takeIf { boundId == null }
    return CameraTelemetry(
        openedId = openedId,
        activePhysicalId = activeId,
        focalLengthMm = (physical ?: this)[CaptureResult.LENS_FOCAL_LENGTH],
        zoomRatio = if (Build.VERSION.SDK_INT >= 30) get(CaptureResult.CONTROL_ZOOM_RATIO) else null,
        activeArray = sensorId?.let(map.activeArrays::get),
        outputPhysicalId = outputId,
        capture = (physical ?: this).measuredControls(),
    )
}

private fun CaptureResult.measuredControls(): CaptureTelemetry {
    val af = get(CaptureResult.CONTROL_AF_STATE)
    return CaptureTelemetry(
        iso = get(CaptureResult.SENSOR_SENSITIVITY),
        exposureTimeNs = get(CaptureResult.SENSOR_EXPOSURE_TIME),
        focusDistance = get(CaptureResult.LENS_FOCUS_DISTANCE),
        afState = when (af) {
            CaptureResult.CONTROL_AF_STATE_INACTIVE -> "INACTIVE"
            CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN -> "PASSIVE_SCAN"
            CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED -> "PASSIVE_FOCUSED"
            CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN -> "ACTIVE_SCAN"
            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED -> "FOCUSED_LOCKED"
            CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED -> "NOT_FOCUSED_LOCKED"
            CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED -> "PASSIVE_UNFOCUSED"
            else -> af?.toString()
        },
        awbMode = when (val mode = get(CaptureResult.CONTROL_AWB_MODE)) {
            CaptureResult.CONTROL_AWB_MODE_OFF -> "OFF"
            CaptureResult.CONTROL_AWB_MODE_AUTO -> "AUTO"
            else -> mode?.toString()
        },
        gains = get(CaptureResult.COLOR_CORRECTION_GAINS)?.let {
            RggbGains(it.red, it.greenEven, it.greenOdd, it.blue)
        },
        evSteps = get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION),
        aeLocked = get(CaptureResult.CONTROL_AE_LOCK),
        afLocked = af?.let { it == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
            it == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED },
        aeMode = when (val mode = get(CaptureResult.CONTROL_AE_MODE)) {
            CaptureResult.CONTROL_AE_MODE_OFF -> "OFF"
            CaptureResult.CONTROL_AE_MODE_ON -> "ON"
            else -> mode?.toString()
        },
        afMode = when (val mode = get(CaptureResult.CONTROL_AF_MODE)) {
            CaptureResult.CONTROL_AF_MODE_OFF -> "OFF"
            CaptureResult.CONTROL_AF_MODE_AUTO -> "AUTO"
            CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE -> "CONTINUOUS_PICTURE"
            else -> mode?.toString()
        },
    )
}

internal fun Context.previewRotationDegrees(): Int {
    val display = getSystemService(android.hardware.display.DisplayManager::class.java)
        .getDisplay(android.view.Display.DEFAULT_DISPLAY)
    return when (display?.rotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }
}
