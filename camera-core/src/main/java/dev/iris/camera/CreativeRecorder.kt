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
import android.util.Range
import android.view.OrientationEventListener
import android.view.Surface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A single camera stream and a fresh pair of 3A locks per creative take. */
internal class CreativeRecorder(
    private val context: Context, private val manager: CameraManager, private val captures: CaptureBridge,
) {
    @SuppressLint("MissingPermission")
    suspend fun stream(
        surface: Surface, map: LensCapabilityMap, lens: LensCapabilities, preview: PreviewSpec,
        route: LensRoute, option: VideoOption?, session: CreativeSession, publish: (CameraTelemetry) -> Unit,
    ) {
        val owner = CameraPreview.Owner()
        val rotation = object : OrientationEventListener(context) {
            @Volatile var angle: Int? = null
            override fun onOrientationChanged(orientation: Int) {
                if (orientation != ORIENTATION_UNKNOWN) angle = ((orientation + 45) / 90 * 90) % 360
            }
        }
        val recorder = option?.let {
            require(Build.VERSION.SDK_INT >= 33 && it.main10 && it.pipeline == VideoPipelineMode.CLEAN_GPU)
            TimelapseRecorder(context, it, session)
        }
        var opening = false
        var renderer: RenderSession? = null
        try {
            val size = if (option == null) lens.lightPaintSizes.getValue(route) else null
            val plan = RenderPlan(surface, preview, context.previewRotationDegrees(), option,
                looks = { captures.looks.copy(lutBakeIn = false) },
                monitoring = { captures.monitoring }, onHistogram = captures.histogram,
                p010 = recorder?.prepare(), lightPaintSize = size,
                timelapseIntervalMs = option?.let { session.settings.timelapseIntervalMs },
                onFrameCount = { count -> session.update { it.copy(frames = count) } })
            val render = checkNotNull(captures.renderer).open(plan)
            renderer = render
            val target = checkNotNull(render.cameraSurface)
            val executor = context.mainExecutor
            manager.openCamera(route.cameraId, executor, owner.deviceCallback)
            opening = true
            val device = withTimeoutOrNull(5000) { owner.opened.await() } ?: error("Creative camera open timed out")
            val output = OutputConfiguration(target).apply {
                (route as? LensRoute.LogicalPhysicalSurface)?.let { setPhysicalCameraId(it.physicalId) }
                if (Build.VERSION.SDK_INT >= 33) setTimestampBase(OutputConfiguration.TIMESTAMP_BASE_MONOTONIC)
            }
            val configured = CompletableDeferred<CameraCaptureSession?>()
            owner.configuring.set(configured)
            device.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                listOf(output), executor, owner.sessionCallback(configured)))
            val camera = withTimeoutOrNull(5000) { configured.await() } ?: error("Creative stream unavailable")
            val callback = object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    owner.results.trySend(result)
                }
            }
            fun repeatLocked(lock: Boolean) {
                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(target)
                    if (route is LensRoute.LogicalZoomRatio && Build.VERSION.SDK_INT >= 30) {
                        set(CaptureRequest.CONTROL_ZOOM_RATIO, route.ratio)
                    }
                    option?.aeRange?.let { set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(it.first, it.last)) }
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AE_LOCK, lock)
                    set(CaptureRequest.CONTROL_AWB_LOCK, lock)
                    setTag(lock)
                }.build()
                camera.setSingleRepeatingRequest(request, executor, callback)
            }
            val mode = if (option == null) "LightPaint" else "Timelapse"
            var first = true
            var confirmed = false
            suspend fun poll() {
                currentCoroutineContext().ensureActive()
                render.checkHealth()
                val result = withTimeoutOrNull(4000) { owner.results.receive() } ?: error("Creative frame timeout")
                val child = result.physicalResult(route)
                val frame = result.telemetry(device.id, route, map, child)
                publish(frame)
                val ae = child?.get(CaptureResult.CONTROL_AE_LOCK) ?: result[CaptureResult.CONTROL_AE_LOCK]
                val awb = child?.get(CaptureResult.CONTROL_AWB_LOCK) ?: result[CaptureResult.CONTROL_AWB_LOCK]
                val locked = result.request.tag == true && ae == true && awb == true
                check(!confirmed || locked) { "Exposure or white balance lock lost" }
                if (first || (locked && !confirmed)) {
                    Log.i(VERIFY, "$mode TotalCaptureResult frame=${result.frameNumber} aeLocked=$ae awbLocked=$awb " +
                        "aeState=${result[CaptureResult.CONTROL_AE_STATE]} awbState=${result[CaptureResult.CONTROL_AWB_STATE]} " +
                        "crop=${result[CaptureResult.SCALER_CROP_REGION]} $frame")
                    first = false
                }
                confirmed = locked
            }
            if (rotation.canDetectOrientation()) rotation.enable()
            repeatLocked(false)
            val start = if (recorder != null) CameraIntent.StartTimelapse else CameraIntent.StartLightPaint
            do { poll() } while (session.commands.tryReceive().getOrNull() != start)
            val angle = rotation.angle ?: (360 - context.previewRotationDegrees()) % 360
            val orientation = ((preview.sensorOrientation ?: 0) + (if (lens.facing == Facing.FRONT) -angle else angle) + 360) % 360
            try {
                repeatLocked(true)
                val deadline = System.nanoTime() + 4_000_000_000L
                while (!confirmed) {
                    check(System.nanoTime() < deadline) { "AE/AWB lock unconfirmed" }
                    poll()
                }
                val path = if (recorder != null) recorder.record(render, orientation, ::poll)
                    else LightPaintController(context, session, captures.jpegQuality)
                        .capture(render as LightPaintSession, checkNotNull(size), orientation, ::poll)
                session.update { it.copy(lastSavedPath = path, error = null) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                Log.e(VERIFY, "$mode capture failed", failure)
                session.update { it.copy(error = failure.message ?: "$mode capture failed") }
            }
        } finally {
            rotation.disable()
            try {
                if (opening) withContext(NonCancellable) { owner.close(route.cameraId) }
            } finally {
                try { renderer?.close() } finally { recorder?.close() }
            }
        }
    }
}
