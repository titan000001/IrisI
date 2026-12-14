package dev.iris.camera

import android.annotation.SuppressLint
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One owner per open. Callback objects and results never cross between sessions. */
internal class CameraPreview(private val manager: CameraManager, private val executor: Executor) {
    @SuppressLint("MissingPermission") // MainActivity gates Start on the runtime CAMERA grant.
    suspend fun stream(
        route: LensRoute,
        surface: Surface,
        map: LensCapabilityMap,
        publish: (CameraTelemetry) -> Unit,
    ) {
        check(surface.isValid) { "Preview surface destroyed before open" }
        val owner = Owner()
        manager.openCamera(route.cameraId, executor, owner.deviceCallback)
        try {
            val device = withTimeoutOrNull(OPEN_MS) { owner.opened.await() } ?: error("Camera open timed out")
            currentCoroutineContext().ensureActive()
            check(surface.isValid) { "Preview surface destroyed during open" }
            val output = OutputConfiguration(surface).apply {
                if (route is LensRoute.LogicalPhysicalSurface) setPhysicalCameraId(route.physicalId)
            }
            val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                if (route is LensRoute.LogicalZoomRatio) {
                    check(Build.VERSION.SDK_INT >= 30)
                    set(CaptureRequest.CONTROL_ZOOM_RATIO, route.ratio)
                }
            }.build()
            device.createCaptureSession(SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR, listOf(output), executor, owner.sessionCallback
            ))
            val session = withTimeoutOrNull(OPEN_MS) { owner.configured.await() }
                ?: error("Preview configuration timed out")
            currentCoroutineContext().ensureActive()
            val callback = object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult,
                ) {
                    owner.results.trySend(result)
                }
            }
            session.setSingleRepeatingRequest(request, executor, callback)
            var previous: CameraTelemetry? = null
            while (true) {
                val result = withTimeoutOrNull(FRAME_MS) { owner.results.receive() }
                    ?: error("No preview capture result")
                val frame = result.telemetry(device.id, route, map)
                if (previous == null || previous.activePhysicalId != frame.activePhysicalId ||
                    previous.outputPhysicalId != frame.outputPhysicalId) {
                    val event = if (previous == null) "First TotalCaptureResult" else "Active physical ID changed"
                    Log.i(VERIFY, "$event frame=${result.frameNumber} timestampNs=${result[CaptureResult.SENSOR_TIMESTAMP]} " +
                        "boundOutput=${(route as? LensRoute.LogicalPhysicalSurface)?.physicalId} " +
                        "requestedZoom=${(route as? LensRoute.LogicalZoomRatio)?.ratio} $frame")
                }
                if (previous != frame) publish(frame)
                previous = frame
            }
        } finally {
            withContext(NonCancellable) { owner.close(route.cameraId) }
        }
    }

    private class Owner {
        val opened = CompletableDeferred<CameraDevice>()
        val configured = CompletableDeferred<CameraCaptureSession>()
        val results = Channel<TotalCaptureResult>(Channel.CONFLATED)
        private val closed = CompletableDeferred<Unit>()
        private val stopping = AtomicBoolean()
        private val device = AtomicReference<CameraDevice>()
        private val session = AtomicReference<CameraCaptureSession>()

        private fun fail(reason: String) {
            val error = IllegalStateException(reason)
            opened.completeExceptionally(error)
            configured.completeExceptionally(error)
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

        val sessionCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(value: CameraCaptureSession) {
                session.set(value)
                if (stopping.get() || !configured.complete(value)) value.close()
            }

            override fun onConfigureFailed(value: CameraCaptureSession) {
                fail("Camera rejected the output configuration")
                value.close()
            }
        }

        suspend fun close(id: String) {
            stopping.set(true)
            results.cancel()
            // close() stops repeating. A pending onOpened/onConfigured closes itself above.
            try {
                session.getAndSet(null)?.close()
            } finally {
                device.getAndSet(null)?.close()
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
private fun TotalCaptureResult.telemetry(
    openedId: String, route: LensRoute, map: LensCapabilityMap,
): CameraTelemetry {
    val activeId = if (Build.VERSION.SDK_INT >= 29) get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID) else null
    val boundId = (route as? LensRoute.LogicalPhysicalSurface)?.physicalId
    val physical = (boundId ?: activeId)?.let { id ->
        if (Build.VERSION.SDK_INT >= 31) physicalCameraTotalResults[id] else physicalCameraResults[id]
    }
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
    )
}
