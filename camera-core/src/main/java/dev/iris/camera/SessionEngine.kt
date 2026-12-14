package dev.iris.camera

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One immutable target per transition. A newer target cancels and joins the previous owner. */
internal class SessionEngine<S : Any>(
    scope: CoroutineScope,
    private val deviceLock: Mutex,
    private val discover: () -> LensCapabilityMap,
    private val stream: suspend (LensRoute, S, LensCapabilityMap, (CameraTelemetry) -> Unit) -> Unit,
    private val log: (String) -> Unit,
) {
    private data class Target<S>(
        val started: Boolean = false,
        val key: String? = null,
        val surface: S? = null,
        val size: Dimensions? = null,
        val token: Long = -1,
        val attempt: Int = 0,
        val revision: Long = 0,
    )

    private val wanted = MutableStateFlow(Target<S>())
    private val current = MutableStateFlow(CameraState())
    val state = current.asStateFlow()

    init {
        scope.launch {
            wanted.collectLatest { target ->
                try {
                    reconcile(target)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    log("Discovery failed: $error")
                    current.value = CameraState(phase = CameraPhase.ERROR, message = "Camera unavailable")
                }
            }
        }
    }

    fun start() = wanted.update { it.copy(started = true) }
    // Preserve the lifecycle boundary even if resume arrives before the collector runs.
    fun stop() = wanted.update { it.copy(started = false, attempt = 0, revision = it.revision + 1) }

    fun select(key: String) {
        val snapshot = current.value
        if (snapshot.map.lenses.none { it.key == key }) return
        wanted.update {
            if (it.key == key && snapshot.phase != CameraPhase.ERROR) it
            else it.copy(key = key, attempt = 0, revision = it.revision + 1)
        }
    }

    fun attach(surface: S, size: Dimensions, token: Long) = wanted.update {
        if (token < it.token || (token == it.token && it.surface == null)) it
        else it.copy(surface = surface, size = size, token = token)
    }

    fun detach(token: Long) = wanted.update {
        if (token < it.token) it else it.copy(surface = null, size = null, token = token)
    }

    private suspend fun reconcile(target: Target<S>) {
        if (!target.started) {
            current.value = CameraState()
            return
        }
        val before = current.value
        val map = before.map.takeIf { it.lenses.isNotEmpty() } ?: run {
            current.value = CameraState(phase = CameraPhase.DISCOVERING)
            discover().also { log("Discovered $it") }
        }
        currentCoroutineContext().ensureActive()
        val lens = map.lenses.firstOrNull { it.key == target.key } ?: map.lenses.firstOrNull()
        if (lens == null) {
            current.value = CameraState(CameraPhase.ERROR, map, message = "No compatible camera")
            return
        }
        if (before.selectedKey != lens.key) log("Switch to ${lens.key} $map")
        // Prefer the best advertised size on each route, then try alternate sizes.
        val plans = lens.routes.map { it to it.sizes.first() } + lens.routes.flatMap { route ->
            route.sizes.drop(1).take(2).map { route to it }
        }
        val (route, size) = plans[target.attempt]
        val spec = PreviewSpec(size, route.sensorOrientation, lens.facing)
        val waiting = CameraState(CameraPhase.WAITING_FOR_SURFACE, map, lens.key, spec)
        if (target.size != size || target.surface == null) {
            current.value = waiting
            if (target.surface != null) {
                // Replacing a SurfaceView is asynchronous. A new callback cancels this wait.
                delay(1_500)
                log("Holder delivered ${target.size} instead of $size")
                if (target.attempt < plans.lastIndex) {
                    wanted.compareAndSet(target, target.copy(attempt = target.attempt + 1))
                } else {
                    current.value = waiting.copy(phase = CameraPhase.ERROR, message = "Preview size unavailable")
                }
            }
            return
        }
        deviceLock.withLock {
            if (wanted.value != target) return
            current.value = waiting.copy(phase = CameraPhase.OPENING)
            try {
                log("Opening key=${lens.key} size=$size route=$route")
                stream(route, target.surface, map) { frame ->
                    if (wanted.value == target) {
                        val mismatch = when (route) {
                            is LensRoute.DirectOpen -> false
                            is LensRoute.LogicalPhysicalSurface -> frame.outputPhysicalId != route.physicalId &&
                                frame.activePhysicalId != route.physicalId
                            is LensRoute.LogicalZoomRatio -> frame.activePhysicalId != lens.physicalId
                        }
                        current.value = waiting.copy(phase = CameraPhase.STREAMING, telemetry = frame,
                            message = if (mismatch) "Requested lens unconfirmed" else null)
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                log("Preview failed key=${lens.key} attempt=${target.attempt}: $error")
                if (target.attempt < plans.lastIndex && error !is SecurityException) {
                    wanted.compareAndSet(target, target.copy(attempt = target.attempt + 1))
                } else {
                    current.value = waiting.copy(phase = CameraPhase.ERROR, message = "Preview unavailable · tap a lens to retry")
                }
            }
        }
    }
}
