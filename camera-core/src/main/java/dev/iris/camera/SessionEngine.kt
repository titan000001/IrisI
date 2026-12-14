package dev.iris.camera

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One immutable target per transition. A newer target cancels and joins the previous owner. */
internal class SessionEngine<S : Any>(
    private val scope: CoroutineScope,
    private val deviceLock: Mutex,
    private val discover: () -> LensCapabilityMap,
    private val stream: suspend (
        LensRoute, S, LensCapabilityMap, LensCapabilities, PreviewSpec,
        StateFlow<ManualControls>, (CameraTelemetry) -> Unit,
    ) -> Unit,
    private val log: (String) -> Unit,
    private val captures: CaptureBridge = CaptureBridge(),
    private val videoStream: (suspend (
        S, LensCapabilityMap, LensCapabilities, PreviewSpec, StateFlow<ManualControls>,
        VideoSettings, VideoSession, (CameraTelemetry) -> Unit,
    ) -> Unit)? = null,
) {
    private data class Target<S>(
        val started: Boolean = false,
        val key: String? = null,
        val surface: S? = null,
        val size: Dimensions? = null,
        val token: Long = -1,
        val attempt: Int = 0,
        val revision: Long = 0,
        val mode: CameraMode = CameraMode.PHOTO,
        val settings: VideoSettings? = null,
    )

    private val wanted = MutableStateFlow(Target<S>())
    private val current = MutableStateFlow(CameraState())
    // Controls update the open stream without changing its lifecycle target.
    private val controls = MutableStateFlow(ManualControls())
    private var expireTap: Job? = null
    @Volatile private var videoSession: VideoSession? = null
    val state = current.asStateFlow()

    init {
        captures.publish = { status -> current.update { it.copy(capture = status) } }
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

    @Synchronized
    fun look(intent: CameraIntent.Look) {
        val renderer = captures.renderer ?: return
        if (current.value.video.phase != RecordingPhase.IDLE || current.value.capture.inFlight ||
            current.value.capture.bursting) return
        if (intent is CameraIntent.ImportLut) {
            scope.launch {
                try {
                    val lut = renderer.importLut(intent.uri)
                    val catalog = renderer.catalog()
                    current.update { it.copy(luts = catalog) }
                    look(CameraIntent.SelectLut(lut))
                } catch (error: Exception) {
                    log("LUT import rejected: $error")
                    current.update { it.copy(lookError = error.message ?: "Invalid cube") }
                }
            }
            return
        }
        val old = captures.looks
        val next = when (intent) {
            is CameraIntent.SelectLut -> old.copy(activeLut = intent.lut?.takeIf { it in current.value.luts }, lutBakeIn = false)
            is CameraIntent.SetLutBakeIn -> old.copy(lutBakeIn = intent.bake && old.activeLut != null)
            is CameraIntent.SetCrispness -> old.copy(crispness = intent.enabled)
            else -> return // SAF is launched by the Activity.
        }
        captures.looks = next
        current.update { it.copy(looks = next, lookError = null) }
        log("Look selected id=${next.activeLut?.id} bake=${next.lutBakeIn} crispness=${next.crispness}")
    }

    fun capture(intent: CameraIntent.Capture) {
        if (state.value.phase == CameraPhase.STREAMING && wanted.value.mode == CameraMode.PHOTO) captures.send(intent)
    }

    @Synchronized
    fun video(intent: CameraIntent.Video) {
        val state = current.value
        val target = wanted.value
        if (intent == CameraIntent.StopRecording) {
            videoSession?.stop()
            return
        }
        if (state.capture.inFlight || state.capture.bursting || state.video.phase != RecordingPhase.IDLE) return
        if (intent is CameraIntent.SetMode) {
            if (target.mode != intent.mode) wanted.update { it.copy(mode = intent.mode, attempt = 0) }
            return
        }
        if (target.mode != CameraMode.VIDEO || state.mode != CameraMode.VIDEO) return
        if (intent == CameraIntent.StartRecording) {
            if (state.phase == CameraPhase.STREAMING && state.message == null &&
                (state.video.settings?.option?.profile != ColorProfile.LOG || state.video.logAccepted == true)
            ) videoSession?.start()
            return
        }
        val caps = state.activeLens?.video ?: return
        val next = caps.resolve(target.settings ?: state.video.settings, intent) ?: return
        wanted.update { it.copy(settings = next, attempt = 0) }
    }
    // Preserve the lifecycle boundary even if resume arrives before the collector runs.
    fun stop() = wanted.update { it.copy(started = false, attempt = 0, revision = it.revision + 1) }

    @Synchronized
    fun control(intent: CameraIntent.Control) {
        val state = current.value
        val lens = state.activeLens ?: return
        if (state.phase != CameraPhase.STREAMING) return
        val old = controls.value
        val requested = when (intent) {
            is CameraIntent.SetIso -> old.copy(iso = intent.iso)
            is CameraIntent.SetShutter -> old.copy(exposureTimeNs = intent.exposureTimeNs)
            is CameraIntent.SetFocus -> old.copy(focusDistance = intent.focusDistance, meteringPoint = null)
            is CameraIntent.SetWhiteBalance -> old.copy(whiteBalance = intent.whiteBalance)
            is CameraIntent.SetEv -> old.copy(evSteps = intent.steps)
            is CameraIntent.SetLocks -> old.copy(
                aeLocked = intent.aeLocked ?: old.aeLocked,
                afLocked = intent.afLocked ?: old.afLocked,
                meteringPoint = old.meteringPoint.takeUnless { old.afLocked && intent.afLocked == false },
            )
            is CameraIntent.TapToFocus -> {
                val ae = !old.manualExposure && !old.aeLocked && lens.maxAeRegions > 0
                val af = old.focusDistance == null && !old.afLocked && lens.maxAfRegions > 0
                if (!ae && !af) return
                old.copy(meteringPoint = intent.point)
            }
        }
        val next = Manual3AMath.clamp(requested, lens)
        if (intent is CameraIntent.TapToFocus && next.meteringPoint != null) {
            val pending = next.meteringPoint
            expireTap?.cancel()
            expireTap = scope.launch {
                delay(3_000)
                synchronized(this@SessionEngine) {
                    val active = controls.value
                    if (active.meteringPoint == pending && !active.afLocked) {
                        publishControls(active.copy(meteringPoint = null))
                    }
                }
            }
        }
        if (old != next) publishControls(next)
    }

    private fun publishControls(next: ManualControls) {
        log("Controls key=${current.value.selectedKey} $next")
        controls.value = next
        current.update { it.copy(controls = next) }
    }

    fun select(key: String) {
        val snapshot = current.value
        if (snapshot.video.phase != RecordingPhase.IDLE) return
        val lens = snapshot.map.lenses.find { it.key == key } ?: return
        if (wanted.value.mode == CameraMode.VIDEO && lens.video.options.isEmpty()) return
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
            synchronized(this) {
                expireTap?.cancel()
                current.value = CameraState(video = VideoStatus(lastSavedPath = current.value.video.lastSavedPath))
            }
            return
        }
        val before = current.value
        val map = before.map.takeIf { it.lenses.isNotEmpty() } ?: run {
            current.value = CameraState(phase = CameraPhase.DISCOVERING, video = before.video)
            discover().also { map -> log("Discovered lenses=${map.lenses.map { it.key }}") }
        }
        currentCoroutineContext().ensureActive()
        val selected = map.lenses.firstOrNull { it.key == target.key } ?: map.lenses.firstOrNull()
        if (selected == null) {
            current.value = CameraState(CameraPhase.ERROR, map, message = "No compatible camera")
            return
        }
        // Prefer the best advertised size on each route, then try alternate sizes.
        val settings = if (target.mode == CameraMode.VIDEO) selected.video.resolve(target.settings) else null
        val videoPlans = settings?.previewPlans(selected.video).orEmpty()
        val plans = if (target.mode == CameraMode.VIDEO) videoPlans.map { it.first.route to it.second }
        else selected.routes.map { it to it.sizes.first() } + selected.routes.flatMap { route ->
            route.sizes.drop(1).take(2).map { route to it }
        }
        if (target.attempt !in plans.indices) {
            current.value = CameraState(CameraPhase.ERROR, map, selected.key,
                activeLens = selected, mode = target.mode, message = "No compatible video combination")
            return
        }
        val take = settings?.copy(option = videoPlans[target.attempt].first)
        val (route, size) = plans[target.attempt]
        val routed = selected.forRoute(route, map)
        // The shutter dial and request builder must agree on the longest exposure at this cadence.
        val lens = if (take == null) routed else routed.copy(manual = routed.manual.copy(
            exposureTimeRangeNs = routed.exposureTimeRangeNs?.let { range ->
                (range.first..minOf(range.last, 1_000_000_000L / take.option.fps)).takeUnless { it.isEmpty() }
            },
        ))
        val spec = PreviewSpec(size, route.sensorOrientation, lens.facing, take?.option?.size)
        val catalog = before.luts.ifEmpty { captures.renderer?.catalog().orEmpty() }
        val waiting = synchronized(this) {
            if (wanted.value != target) return
            expireTap?.cancel()
            val next = Manual3AMath.clamp(controls.value.copy(meteringPoint = null), lens)
            if (next != controls.value) log("Clamped key=${lens.key} $next")
            controls.value = next
            CameraState(CameraPhase.WAITING_FOR_SURFACE, map, lens.key, spec,
                activeLens = lens, controls = next, mode = target.mode,
                looks = captures.looks, luts = catalog, gpuAvailable = captures.renderer != null,
                video = VideoStatus(settings = take, lastSavedPath = before.video.lastSavedPath,
                    actual = before.video.actual.takeIf { take != null && take == before.video.settings },
                    error = before.video.error.takeIf { take != null && take == before.video.settings })
            ).also { current.value = it }
        }
        if (target.size != size || target.surface == null) {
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
                log("Opening key=${lens.key} size=$size camera=${route.cameraId} " +
                    "route=${route.javaClass.simpleName} effective=${lens.manual}")
                val report: (CameraTelemetry) -> Unit = { frame ->
                    if (wanted.value == target) {
                        val mismatch = when (route) {
                            is LensRoute.DirectOpen -> false
                            is LensRoute.LogicalPhysicalSurface -> frame.outputPhysicalId != route.physicalId &&
                                frame.activePhysicalId != route.physicalId
                            is LensRoute.LogicalZoomRatio -> frame.activePhysicalId != lens.physicalId
                        }
                        current.update { it.copy(phase = CameraPhase.STREAMING, telemetry = frame,
                            message = if (mismatch) "Requested lens unconfirmed" else null) }
                    }
                }
                if (take == null) {
                    stream(route, target.surface, map, lens, spec, controls.asStateFlow(), report)
                } else {
                    val session = VideoSession { change ->
                        current.update { it.copy(video = change(it.video)) }
                    }
                    videoSession = session
                    try {
                        checkNotNull(videoStream)(target.surface, map, lens, spec,
                            controls.asStateFlow(), take, session, report)
                    } finally {
                        videoSession = null
                    }
                    // A surface-input codec is single use after EOS. Reopen the same plan.
                    wanted.compareAndSet(target, target.copy(revision = target.revision + 1))
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                log("Preview failed key=${lens.key} attempt=${target.attempt}: $error")
                if (target.attempt < plans.lastIndex && error !is SecurityException) {
                    wanted.compareAndSet(target, target.copy(attempt = target.attempt + 1))
                } else if (take?.option?.pipeline == VideoPipelineMode.RAW_ISP && error !is SecurityException &&
                    current.value.video.phase == RecordingPhase.IDLE && VideoPipelineMode.CLEAN_GPU in lens.pipelines) {
                    // Only change paths in preview. A failed take must never silently restart on a different path.
                    val clean = checkNotNull(lens.video.resolve(take, CameraIntent.SetPipeline(VideoPipelineMode.CLEAN_GPU)))
                    log("RAW ISP unavailable, reverting to CLEAN_GPU key=${lens.key} reason=${error.message}")
                    current.update { it.copy(video = it.video.copy(settings = clean, actual = null,
                        error = "RAW ISP unavailable · switched to Clean")) }
                    wanted.compareAndSet(target, target.copy(settings = clean, attempt = 0))
                } else {
                    current.value = waiting.copy(phase = CameraPhase.ERROR, message = if (take == null)
                        "Preview unavailable · tap a lens to retry" else "Video unavailable · ${error.message}")
                }
            }
        }
    }
}

/** A one-shot request mailbox belonging to exactly one configured camera session. */
internal class VideoSession(val update: ((VideoStatus) -> VideoStatus) -> Unit) {
    @Volatile var requested = false
        private set
    @Volatile var stopping = false
        private set

    fun start() {
        if (requested) return
        update { it.copy(phase = RecordingPhase.RECORDING, actual = null, elapsedMs = 0, error = null) }
        requested = true
    }

    fun stop() {
        if (!requested) return
        update { it.copy(phase = RecordingPhase.STOPPING) }
        stopping = true
    }
}

/** Only a bound output can override individual sensor keys beyond the shared range. */
internal fun LensCapabilities.forRoute(route: LensRoute, map: LensCapabilityMap): LensCapabilities {
    val p = if (route is LensRoute.DirectOpen) manual
        else map.capabilitiesById[route.cameraId] ?: ManualCapabilities()
    val regions = route.cameraId in map.activeArrays && route.sensorOrientation != null
    val continuous = manual.supportsContinuousAf && p.supportsContinuousAf
    val auto = manual.supportsAutoAf && p.supportsAutoAf
    val trigger = supportsAfLock && p.supportsAfLock && (continuous || auto)
    val focus = minFocusDistance?.let { child -> p.minFocusDistance?.let { minOf(child, it) } }
    val bound = route is LensRoute.LogicalPhysicalSurface
    return copy(manual = manual.copy(
        physicalIso = bound && p.physicalIso,
        physicalExposure = bound && p.physicalExposure,
        physicalFrameDuration = bound && p.physicalFrameDuration,
        supportsManualSensor = supportsManualSensor && p.supportsManualSensor,
        isoRange = if (bound && p.physicalIso) isoRange else isoRange.intersectRange(p.isoRange),
        exposureTimeRangeNs = if (bound && p.physicalExposure) exposureTimeRangeNs
        else exposureTimeRangeNs?.let { a -> p.exposureTimeRangeNs?.let { b ->
            (maxOf(a.first, b.first)..minOf(a.last, b.last)).takeUnless { it.isEmpty() }
        } },
        minFocusDistance = focus,
        aeCompensationRange = aeCompensationRange.intersectRange(p.aeCompensationRange),
        aeCompensationStep = p.aeCompensationStep,
        maxAeRegions = if (regions) minOf(maxAeRegions, p.maxAeRegions) else 0,
        maxAfRegions = if (regions && trigger) minOf(maxAfRegions, p.maxAfRegions) else 0,
        supportsManualFocus = supportsManualFocus && p.supportsManualFocus && (focus ?: 0f) > 0f,
        supportsManualWb = supportsManualWb && p.supportsManualWb,
        colorTemperatureRange = manual.colorTemperatureRange.intersectRange(p.colorTemperatureRange),
        supportsAutoWb = manual.supportsAutoWb && p.supportsAutoWb,
        supportsAeLock = supportsAeLock && p.supportsAeLock,
        supportsAfLock = trigger,
        supportsContinuousAf = continuous,
        supportsAutoAf = auto,
    ))
}

private fun IntRange?.intersectRange(other: IntRange?): IntRange? {
    if (this == null || other == null) return null
    return (maxOf(first, other.first)..minOf(last, other.last)).takeUnless { it.isEmpty() }
}
