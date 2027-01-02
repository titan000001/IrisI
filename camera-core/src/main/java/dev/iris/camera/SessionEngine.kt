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
    private val creativeStream: (suspend (
        S, LensCapabilityMap, LensCapabilities, PreviewSpec, LensRoute, VideoOption?,
        CreativeSession, (CameraTelemetry) -> Unit,
    ) -> Unit)? = null,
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
        val preset: ResolvedPreset? = null,
    )

    private var defaults = AppSettings()
    private val wanted = MutableStateFlow(Target<S>())
    // The previous owner can remain STREAMING while collectLatest waits for it to close.
    // Only a frame from the current target admits commands to that owner.
    @Volatile private var liveTarget: Target<S>? = null
    // StateFlow can coalesce A -> B -> A without replacing the owner. Match by value,
    // including the revision and surface token, just as the collector does.
    private fun isLive(target: Target<S>) = target.started && liveTarget == target &&
        current.value.phase == CameraPhase.STREAMING

    @Synchronized fun preferences(value: AppSettings, initial: Boolean = false) {
        val old = defaults
        defaults = value
        captures.preferRawPreview = value.preferRawPreview
        if (!initial && old.preferRawPreview != value.preferRawPreview) {
            wanted.update {
                if (it.mode == CameraMode.PHOTO) it.copy(revision = it.revision + 1, attempt = 0, preset = null) else it
            }
        }
        if (initial) wanted.update { it.copy(mode = value.mode) }
        if (initial || old.still != value.still) {
            captures.preferredCapture = captures.preferredCapture.copy(mode = value.still)
            if (!initial) capture(CameraIntent.SetCaptureMode(value.still))
        }
        if (initial || value.zebra != old.zebra) monitor(CameraIntent.SetZebraThreshold(value.zebra))
        if (initial || value.guide != old.guide) monitor(CameraIntent.SetFrameGuide(value.guide))
        if (initial || value.effectivePeakingColor != old.effectivePeakingColor) {
            monitor(CameraIntent.SetPeakingColor(value.effectivePeakingColor))
        }
        if (initial || value.effectivePeakingSensitivity != old.effectivePeakingSensitivity) {
            monitor(CameraIntent.SetPeakingSensitivity(value.effectivePeakingSensitivity))
        }
        if (initial || value.effectiveScopeMode != old.effectiveScopeMode) {
            monitor(CameraIntent.SetScopeMode(value.effectiveScopeMode))
        }
        captures.lockAeOnRecord = value.lockAeOnRecord
        captures.lockAfOnRecord = value.lockAfOnRecord
        captures.lockAwbOnRecord = value.lockAwbOnRecord
        captures.videoStabilization = value.effectiveVideoStabilization
        if (!initial && value.bake != old.bake) look(CameraIntent.SetLutBakeIn(value.bake))
        if (!initial && (value.pipeline != old.pipeline || value.profile != old.profile ||
                value.bitrate != old.bitrate || value.mic != old.mic || value.rate != old.rate ||
                value.audioBitrate != old.audioBitrate || value.preferredAudioInput != old.preferredAudioInput ||
                value.effectiveVideoStabilization != old.effectiveVideoStabilization)) {
            val caps = current.value.activeLens?.video
            wanted.update {
                if (it.mode == CameraMode.VIDEO && caps != null) {
                    val nextSettings = if (value.effectiveVideoStabilization != old.effectiveVideoStabilization &&
                        it.settings != null && it.settings.option in caps.options
                    ) it.settings else value.videoFor(caps)
                    it.copy(settings = nextSettings, preset = null, attempt = 0, revision = it.revision + 1)
                } else it
            }
        }
    }
    private val current = MutableStateFlow(CameraState())
    // Controls update the open stream without changing its lifecycle target.
    private val controls = MutableStateFlow(ManualControls())
    private var compensationStep: Float? = null
    private var expireTap: Job? = null
    // Only the collector consumes a preset. Surface callbacks and alternate routes retain its revision.
    private var confirmedPresetRevision = -1L
    @Volatile private var creativeSession: CreativeSession? = null
    @Volatile private var videoSession: VideoSession? = null
    val state = current.asStateFlow()
    internal val rememberedVideo: VideoSettings? get() = wanted.value.settings

    init {
        captures.histogram = { data ->
            current.update { if (it.monitoring.showHistogram) it.copy(histogram = data) else it }
        }
        captures.publish = { status ->
            // A JPEG-only route can adapt a RAW preference temporarily. Only explicit edits
            // should replace the user's choice for the next lens.
            current.update { it.copy(capture = status) }
        }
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

    /** Hand one complete plan to collectLatest. The active owner must finish before we install it. */
    @Synchronized
    fun applyPreset(target: ResolvedPreset): Boolean {
        val state = current.value
        val previous = wanted.value
        val mode = target.preset.mode
        if (!isLive(previous) || state.busy) return false
        val lens = state.map.lenses.firstOrNull { it.key == target.lensKey && it.supports(mode) } ?: return false
        if (mode == CameraMode.VIDEO && target.video?.option !in lens.video.options) return false
        expireTap?.cancel()
        // Do not let a concurrent detach or pause resurrect an old holder or a stopped session.
        if (!wanted.compareAndSet(previous, previous.copy(key = target.lensKey, mode = mode,
                settings = target.video, preset = target, attempt = 0, revision = previous.revision + 1))) return false
        current.update { it.copy(phase = CameraPhase.OPENING, telemetry = null, message = null) }
        return true
    }

    @Synchronized
    fun look(intent: CameraIntent.Look) {
        val renderer = captures.renderer ?: return
        if (current.value.busy) return
        if (intent is CameraIntent.RemoveLut) {
            if (intent.lut !in current.value.luts || intent.lut.id.startsWith("asset:")) return
            if (captures.looks.activeLut == intent.lut) look(CameraIntent.SelectLut(null))
            try {
                renderer.removeLut(intent.lut)
                val remaining = renderer.catalog()
                current.update { it.copy(luts = remaining, lookError = null) }
            } catch (e: Exception) {
                current.update { it.copy(lookError = e.message ?: "Could not remove LUT") }
            }
            return
        }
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
        if (intent is CameraIntent.ImportLuts) {
            val uris = intent.uris.distinct()
            if (uris.isEmpty()) return
            scope.launch {
                val result = renderer.importLuts(uris)
                val catalog = renderer.catalog()
                val error = formatLutBatchError(result)
                applyImportedBatch(catalog, result, error)
            }
            return
        }
        val old = captures.looks
        val next = when (intent) {
            is CameraIntent.SelectLut -> intent.lut?.takeIf { it in current.value.luts }.let {
                old.copy(activeLut = it, lutBakeIn = defaults.bake && it != null)
            }
            is CameraIntent.SetLutBakeIn -> old.copy(lutBakeIn = intent.bake && old.activeLut != null)
            is CameraIntent.SetCrispness -> old.copy(crispness = intent.enabled)
            else -> return // SAF is launched by the Activity.
        }
        captures.looks = next
        current.update { it.copy(looks = next, lookError = null) }
        log("Look selected id=${next.activeLut?.id} bake=${next.lutBakeIn} crispness=${next.crispness}")
    }

    @Synchronized
    private fun applyImportedBatch(catalog: List<LutAsset>, result: LutBatchImportResult, error: String?) {
        val selected = result.imported.lastOrNull()?.takeIf {
            it in catalog && !current.value.busy
        }
        if (selected != null) {
            val next = captures.looks.copy(activeLut = selected, lutBakeIn = defaults.bake)
            captures.looks = next
            current.update { it.copy(luts = catalog, looks = next, lookError = error) }
            log("Batch LUT import imported=${result.imported.size} failed=${result.failures.size} active=${selected.id}")
        } else {
            current.update { it.copy(luts = catalog, lookError = error) }
            log("Batch LUT import imported=${result.imported.size} failed=${result.failures.size} error=$error")
        }
    }

    @Synchronized
    fun monitor(intent: CameraIntent.Monitoring) {
        val old = captures.monitoring
        val next = when (intent) {
            is CameraIntent.DeviceLevel -> {
                current.update { it.copy(deviceLevel = intent.level) }
                return
            }
            is CameraIntent.SetHistogram -> old.copy(showHistogram = intent.enabled)
            is CameraIntent.SetZebras -> old.copy(showZebras = intent.enabled)
            is CameraIntent.SetZebraThreshold -> old.copy(zebraThresholdIre = intent.ire.coerceIn(70, 100))
            is CameraIntent.SetFocusPeaking -> old.copy(showFocusPeaking = intent.enabled)
            is CameraIntent.SetPeakingColor -> old.copy(peakingColor = intent.color)
            is CameraIntent.SetPeakingSensitivity -> old.copy(peakingSensitivity = intent.sensitivity)
            is CameraIntent.SetScopeMode -> old.copy(scopeMode = intent.mode)
            is CameraIntent.SetFalseColor -> old.copy(showFalseColor = intent.enabled)
            is CameraIntent.SetLeveler -> old.copy(showLeveler = intent.enabled)
            is CameraIntent.SetFrameGuide -> old.copy(frameGuide = intent.guide)
        }
        captures.monitoring = next
        current.update { it.copy(monitoring = next, histogram = it.histogram.takeIf { next.showHistogram }) }
        log("Monitoring $next level=" + current.value.deviceLevel)
    }

    @Synchronized
    fun creative(intent: CameraIntent.Creative) {
        val state = current.value
        val target = wanted.value
        if (state.mode != target.mode || !target.started || !state.mode.isCreative) return
        val status = state.creative
        val next = status.configure(intent, state.mode, state.activeLens)
        if (status != next) {
            current.update { it.copy(creative = next, phase = CameraPhase.OPENING) }
            wanted.update { it.copy(revision = it.revision + 1, attempt = 0, preset = null) }
            return
        }
        val owner = creativeSession ?: return
        if (!isLive(target)) return
        val paint = state.mode == CameraMode.LIGHT_PAINT
        val accepted = when (intent) {
            CameraIntent.StartTimelapse -> !paint && !status.busy
            CameraIntent.StopTimelapse -> !paint && status.phase == CreativePhase.ACTIVE
            CameraIntent.StartLightPaint -> paint && (!status.busy || status.phase == CreativePhase.PAUSED)
            CameraIntent.PauseLightPaint -> paint && status.phase == CreativePhase.ACTIVE
            CameraIntent.StopAndSaveLightPaint, CameraIntent.ResetLightPaint -> paint &&
                status.phase in listOf(CreativePhase.ACTIVE, CreativePhase.PAUSED)
            else -> false
        }
        if (!accepted) return
        if (!status.busy) {
            if (state.message != null) return
            owner.update { it.copy(phase = CreativePhase.LOCKING, frames = 0, elapsedMs = 0,
                error = null, lastSavedPath = null) }
        }
        owner.commands.trySend(intent)
    }

    @Synchronized
    fun capture(intent: CameraIntent.Capture) {
        val target = wanted.value
        if (target.mode != CameraMode.PHOTO || !isLive(target)) return
        if ((intent == CameraIntent.CaptureStill || intent == CameraIntent.StartBurst) &&
            (current.value.busy || current.value.message != null)) return
        captures.send(intent)
    }

    @Synchronized
    fun video(intent: CameraIntent.Video) {
        val state = current.value
        val target = wanted.value
        if (intent == CameraIntent.StopRecording) {
            videoSession?.stop()
            return
        }
        if (intent is CameraIntent.SetVideoZoom || intent is CameraIntent.SetLensSelectionLocked) {
            if (state.mode != CameraMode.VIDEO || !isLive(target) || state.message != null ||
                state.video.switchingTo != null || state.video.phase == RecordingPhase.STOPPING) return
            if (intent is CameraIntent.SetLensSelectionLocked) {
                current.update { it.copy(video = it.video.copy(lensSelectionLocked = intent.locked)) }
                return
            }
            if (intent !is CameraIntent.SetVideoZoom || !intent.factor.isFinite()) return
            val opt = state.video.settings?.option
            val halRange = if (opt != null && !state.video.lensSelectionLocked &&
                opt.pipeline == VideoPipelineMode.CLEAN_GPU && opt.route is LensRoute.LogicalZoomRatio
            ) state.activeLens?.zoomRatioRange else null
            if (halRange != null) {
                videoSession?.zoomTo(intent.factor.coerceIn(halRange.start, halRange.endInclusive), halMode = true)
            } else {
                val limit = state.activeLens?.videoZoomLimit ?: return
                videoSession?.zoomTo(intent.factor.coerceIn(1f, limit), halMode = false)
            }
            return
        }
        if (state.creative.busy || state.capture.inFlight || state.capture.bursting || state.video.phase != RecordingPhase.IDLE) return
        if (intent is CameraIntent.SetMode) {
            if (intent.mode.isCreative && state.activeLens?.supports(intent.mode) != true) return
            if (target.mode != intent.mode) wanted.update { it.copy(mode = intent.mode, attempt = 0, preset = null) }
            return
        }
        if (target.mode != CameraMode.VIDEO || state.mode != CameraMode.VIDEO) return
        if (intent == CameraIntent.StartRecording) {
            if (isLive(target) && state.message == null &&
                (state.video.settings?.option?.profile != ColorProfile.LOG || state.video.logAccepted == true)
            ) videoSession?.start()
            return
        }
        val caps = state.activeLens?.video ?: return
        // Apply edits to the combination shown on this lens. A remembered target can belong
        // to the previous lens and may reintroduce an unavailable size, rate or pipeline.
        val base = target.settings?.takeIf { it.option in caps.options } ?: state.video.settings
        val next = caps.resolve(base, intent) ?: return
        wanted.update { it.copy(settings = next, attempt = 0, preset = null) }
    }
    // Preserve the lifecycle boundary even if resume arrives before the collector runs.
    @Synchronized fun stop() {
        wanted.update { it.copy(started = false, attempt = 0, revision = it.revision + 1, preset = null) }
        controls.update { it.copy(torchEnabled = false) }
    }

    @Synchronized
    fun control(intent: CameraIntent.Control) {
        val state = current.value
        val lens = state.activeLens ?: return
        if (state.mode.isCreative || !isLive(wanted.value) || state.capture.inFlight ||
            state.video.phase == RecordingPhase.STOPPING) return
        val old = controls.value
        val requested = when (intent) {
            is CameraIntent.SetIso -> old.copy(iso = intent.iso)
            is CameraIntent.SetShutter -> old.copy(exposureTimeNs = intent.exposureTimeNs)
            is CameraIntent.SetFocus -> old.copy(focusDistance = intent.focusDistance, meteringPoint = null)
            is CameraIntent.SetWhiteBalance -> old.copy(whiteBalance = intent.whiteBalance)
            is CameraIntent.SetEv -> if (old.manualExposure) return else old.copy(evSteps = intent.steps)
            is CameraIntent.SetLocks -> old.copy(
                aeLocked = intent.aeLocked ?: old.aeLocked,
                afLocked = intent.afLocked ?: old.afLocked,
                meteringPoint = old.meteringPoint.takeUnless { old.afLocked && intent.afLocked == false },
            )
            is CameraIntent.SetTorch -> old.copy(torchEnabled = intent.enabled && lens.flashAvailable)
            is CameraIntent.TapToFocus -> {
                val ae = !old.manualExposure && !old.aeLocked && lens.maxAeRegions > 0
                val af = old.focusDistance == null && !old.afLocked && lens.maxAfRegions > 0
                if (!ae && !af) return
                val zoom = if (state.mode == CameraMode.VIDEO) videoSession?.zoom?.applied else null
                old.copy(meteringPoint = intent.point.copy(videoZoom = zoom ?: 1f))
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

    @Volatile private var pendingLensZoom: Float? = null

    @Synchronized
    fun select(key: String, initialZoom: Float? = null) {
        val snapshot = current.value
        if (snapshot.mode == CameraMode.VIDEO && snapshot.video.lensSelectionLocked &&
            snapshot.phase != CameraPhase.ERROR && key != snapshot.selectedKey) return
        val lens = snapshot.map.lenses.find { it.key == key } ?: return
        val clampedZoom = initialZoom?.takeIf { it.isFinite() }?.coerceIn(1f, lens.videoZoomLimit ?: 1f)
        if (snapshot.video.phase == RecordingPhase.RECORDING) {
            val locked = snapshot.video.settings?.option ?: return
            if (lens.producers(locked).isNotEmpty()) videoSession?.requestLens(lens, clampedZoom)
            return
        }
        if (snapshot.busy) return
        if (!lens.supports(wanted.value.mode)) return
        pendingLensZoom = clampedZoom
        wanted.update {
            if (it.key == key && snapshot.phase != CameraPhase.ERROR) it
            else it.copy(key = key, attempt = 0, revision = it.revision + 1, preset = null)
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
        liveTarget = null
        if (!target.started) {
            synchronized(this) {
                expireTap?.cancel()
                val last = current.value
                current.value = CameraState(video = VideoStatus(lastSavedPath = last.video.lastSavedPath),
                    creative = last.creative.copy(phase = CreativePhase.IDLE, frames = 0, elapsedMs = 0,
                        error = null, lastSavedPath = null))
            }
            return
        }
        val before = current.value
        val map = before.map.takeIf { it.lenses.isNotEmpty() } ?: run {
            current.value = CameraState(phase = CameraPhase.DISCOVERING, video = before.video)
            discover().also { map -> log("Discovered lenses=${map.lenses.map { it.key }}") }
        }
        currentCoroutineContext().ensureActive()
        val available = map.lenses.filter { it.supports(target.mode) }
        val preferred = target.key ?: map.defaultLensKey()
        val selected = available.firstOrNull { it.key == preferred } ?: available.firstOrNull()
        if (selected == null && target.mode != CameraMode.PHOTO && map.lenses.isNotEmpty()) {
            // The only compatible lens may have been disconnected while in the background.
            log("No remaining lens for ${target.mode}, returning to photo")
            wanted.compareAndSet(target, target.copy(mode = CameraMode.PHOTO, attempt = 0, preset = null))
            return
        }
        if (selected == null) {
            current.value = CameraState(CameraPhase.ERROR, map, message = "No compatible camera")
            return
        }
        // Prefer the best advertised size on each route, then try alternate sizes.
        val settings = if (target.mode == CameraMode.VIDEO) {
            target.settings?.let { selected.video.resolve(it) } ?: defaults.videoFor(selected.video)
        } else null
        val videoPlans = settings?.previewPlans(selected.video).orEmpty()
        val applying = target.preset?.takeUnless { target.revision == confirmedPresetRevision }
        val preset = applying?.preset
        val creative = preset?.let {
            CreativeStatus(it.timelapseIntervalMs, it.timelapseOutputFps, it.timelapseProfile,
                it.timelapseBitrate, it.lightPaintBlendMode)
        } ?: before.creative.copy(phase = CreativePhase.IDLE).let {
            if (before.mode == target.mode) it else it.copy(frames = 0, elapsedMs = 0, lastSavedPath = null, error = null)
        }
        val timelapse = selected.timelapseOptions.filter { it.matches(creative) }
            .ifEmpty { selected.timelapseOptions.sortedWith(compareBy<VideoOption> {
                it.timelapseProfile != creative.timelapseProfile
            }.thenBy { kotlin.math.abs(it.fps - creative.timelapseOutputFps) }) }
        val plans = when (target.mode) {
            CameraMode.VIDEO -> videoPlans.map { it.first.route to it.second }
            CameraMode.TIMELAPSE -> timelapse.map { it.route to it.route.sizes.first() }
            CameraMode.LIGHT_PAINT -> selected.lightPaintSizes.keys.map { it to it.sizes.first() }
            CameraMode.PHOTO -> selected.routes.map { it to it.sizes.first() } + selected.routes.flatMap { route ->
                route.sizes.drop(1).take(2).map { route to it }
            }
        }
        if (target.attempt !in plans.indices) {
            current.value = CameraState(CameraPhase.ERROR, map, selected.key,
                activeLens = selected, mode = target.mode, message = "No compatible video combination")
            return
        }
        val take = settings?.copy(option = videoPlans[target.attempt].first)
        val (route, size) = plans[target.attempt]
        val lens = if (take == null) selected.forRoute(route, map) else selected.forVideo(take.option, map)
        val retainFraming = take != null && before.mode == CameraMode.VIDEO && before.selectedKey == lens.key && preset == null
        val requestedZoom = pendingLensZoom.also { pendingLensZoom = null }
        val initialZoom = when {
            take == null -> 1f
            requestedZoom != null -> requestedZoom.coerceIn(1f, lens.videoZoomLimit ?: 1f)
            retainFraming -> before.video.zoomTarget.coerceIn(1f, lens.videoZoomLimit ?: 1f)
            else -> 1f
        }
        val lapse = if (target.mode == CameraMode.TIMELAPSE) timelapse[target.attempt] else null
        val paintSize = if (target.mode == CameraMode.LIGHT_PAINT) lens.lightPaintSizes[route] else null
        val spec = PreviewSpec(size, route.sensorOrientation, lens.facing, take?.option?.size ?: lapse?.size ?: paintSize)
        val catalog = before.luts.ifEmpty { captures.renderer?.catalog().orEmpty() }
        val waiting = synchronized(this) {
            if (wanted.value != target) return
            expireTap?.cancel()
            val requested = (preset?.manual3A ?: controls.value.rebaseEv(compensationStep, lens.aeCompensationStep))
                .copy(meteringPoint = null)
            val next = Manual3AMath.clamp(requested, lens)
            compensationStep = lens.aeCompensationStep
            if (next != requested) log("Clamped key=${lens.key} requested=$requested actual=$next")
            if (applying != null) {
                val rig = applying.preset
                captures.looks = applying.looks
                captures.monitoring = rig.monitoring
                captures.preferredCapture = CaptureStatus(mode = rig.captureMode,
                    burstLimit = rig.burstLimit, burstBracketEvStep = rig.burstBracketEvStep)
            }
            controls.value = next
            CameraState(CameraPhase.WAITING_FOR_SURFACE, map, lens.key, spec,
                activeLens = lens, controls = next, mode = target.mode, capture = captures.preferredCapture,
                monitoring = captures.monitoring, deviceLevel = current.value.deviceLevel,
                creative = creative.admit(lapse),
                looks = captures.looks, luts = catalog, gpuAvailable = captures.renderer != null,
                video = VideoStatus(settings = take, zoomTarget = initialZoom, lastSavedPath = before.video.lastSavedPath,
                    lensSelectionLocked = retainFraming && before.video.lensSelectionLocked,
                    actual = before.video.actual.takeIf { take != null && take == before.video.settings },
                    error = before.video.error.takeIf { preset == null && take != null && take == before.video.settings })
            ).also { current.value = it }
        }
        if (target.size != size || target.surface == null) {
            if (target.surface != null) {
                // Resizing the preview buffer is asynchronous. A new callback cancels this wait.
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
                        liveTarget = target
                        val live = current.value
                        val actualRoute = live.video.settings?.option?.route ?: route
                        val halZooming = target.mode == CameraMode.VIDEO && videoSession?.halMode == true
                        val mismatch = !halZooming && !frame.confirms(live.activeLens ?: lens, actualRoute)
                        current.update { it.copy(phase = CameraPhase.STREAMING, telemetry = frame,
                            message = if (mismatch) "Requested lens unconfirmed" else null) }
                        if (preset != null && !mismatch && confirmedPresetRevision != target.revision) {
                            confirmedPresetRevision = target.revision
                            log(current.value.presetReadout(preset, frame))
                        }
                    }
                }
                if (target.mode.isCreative) {
                    val owner = CreativeSession(waiting.creative) { change ->
                        if (wanted.value == target) current.update { it.copy(creative = change(it.creative)) }
                    }
                    creativeSession = owner
                    try {
                        checkNotNull(creativeStream)(target.surface, map, lens, spec, route, lapse, owner, report)
                    } finally {
                        creativeSession = null
                        owner.commands.close()
                    }
                    wanted.compareAndSet(target, target.copy(revision = target.revision + 1, preset = null))
                } else if (take == null) {
                    stream(route, target.surface, map, lens, spec, controls.asStateFlow(), report)
                } else {
                    val session = VideoSession(initialZoom = initialZoom, activate = { active, option ->
                        synchronized(this) {
                            if (wanted.value == target) {
                                expireTap?.cancel()
                                val requested = controls.value.rebaseEv(compensationStep, active.aeCompensationStep)
                                val next = Manual3AMath.clamp(requested.copy(meteringPoint = null), active)
                                compensationStep = active.aeCompensationStep
                                controls.value = next
                                log("Recording controls key=${active.key} $next")
                                current.update { it.copy(selectedKey = active.key, activeLens = active, controls = next,
                                    telemetry = null, video = it.video.copy(zoomTarget = 1f, settings = take.copy(option = option.copy(
                                        size = take.option.size, openGate = take.option.openGate)))) }
                            }
                        }
                    }) { change ->
                        if (wanted.value == target) current.update { it.copy(video = change(it.video)) }
                    }
                    videoSession = session
                    try {
                        checkNotNull(videoStream)(target.surface, map, lens, spec,
                            controls.asStateFlow(), take, session, report)
                    } finally {
                        videoSession = null
                    }
                    // A surface-input codec is single use after EOS. Follow the last confirmed lens.
                    val finished = current.value
                    wanted.compareAndSet(target, target.copy(key = finished.selectedKey,
                        settings = finished.video.settings, attempt = 0, revision = target.revision + 1, preset = null))
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                log("Preview failed key=${lens.key} attempt=${target.attempt}: $error")
                if (target.mode.isCreative && current.value.creative.busy) {
                    current.update { it.copy(creative = it.creative.copy(phase = CreativePhase.IDLE,
                        error = error.message ?: "Creative capture failed")) }
                    wanted.compareAndSet(target, target.copy(revision = target.revision + 1, preset = null))
                } else if (target.attempt < plans.lastIndex && error !is SecurityException) {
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

private fun CameraState.presetReadout(preset: CameraPreset, result: CameraTelemetry) = buildString {
    append("Preset streaming id=${preset.id} name=${preset.name} mode=$mode key=$selectedKey ")
    append("capture=${capture.mode} limit=$burstLimit bracket=$burstBracketEvStep ")
    append("controls=$controls lut=${activeLut?.id} bake=$lutBakeIn crispness=${looks.crispness} $monitoring ")
    video.settings?.let { settings ->
        val opt = settings.option
        append("pipeline=${opt.pipeline} profile=${opt.profile} size=${opt.size} gate=${opt.openGate} ")
        append("fps=${opt.fps} bps=${settings.bitrate} audio=${settings.audio} ")
    }
    if (mode.isCreative) append("creative=$creative ")
    append("firstResult=$result")
}

/** A one-shot request mailbox belonging to exactly one configured camera session. */
internal class VideoSession(
    initialZoom: Float = 1f,
    val activate: (LensCapabilities, VideoOption) -> Unit,
    val update: ((VideoStatus) -> VideoStatus) -> Unit,
) {
    private var pending: LensCapabilities? = null
    private var pendingZoom: Float? = null
    @Volatile var zoom = FrameZoom(initialZoom)
        private set
    @Volatile var halMode = false
        private set

    @Synchronized fun zoomTo(factor: Float, halMode: Boolean = false) {
        if (stopping || pending != null) return
        if (factor == zoom.target && this.halMode == halMode) return
        this.halMode = halMode
        zoom.target = factor
        update { it.copy(zoomTarget = factor) }
    }

    /** Commit a change only after sensor and encoder confirmation. A failed probe must
     * retain the exact framing, manual targets and metering of the original lens. */
    fun confirmLens(originalKey: String, lens: LensCapabilities, option: VideoOption) {
        if (lens.key == originalKey) return
        val landing = (pendingZoom ?: 1f).coerceIn(1f, lens.videoZoomLimit ?: 1f)
        pendingZoom = null
        halMode = false
        zoom = FrameZoom(landing)
        activate(lens, option)
    }

    @Synchronized fun requestLens(lens: LensCapabilities, initialZoom: Float? = null) {
        if (!requested || stopping) return
        pending = lens
        pendingZoom = initialZoom?.coerceIn(1f, lens.videoZoomLimit ?: 1f)
        update { it.copy(switchingTo = lens.key, error = null) }
    }

    @Synchronized fun takeLens(): LensCapabilities? = pending.also { pending = null }

    @Synchronized fun settle(error: String? = null) {
        update { it.copy(switchingTo = pending?.key, error = error) }
    }
    @Volatile var requested = false
        private set
    @Volatile var stopping = false
        private set

    @Synchronized fun start() {
        if (requested) return
        update { it.copy(phase = RecordingPhase.RECORDING, actual = null, elapsedMs = 0, error = null) }
        requested = true
    }

    @Synchronized fun stop() {
        pending = null
        if (!requested) return
        update { it.copy(phase = RecordingPhase.STOPPING, switchingTo = null) }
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
    return copy(rawPreviewSize = rawPreviewSize.takeUnless { route is LensRoute.LogicalZoomRatio }, manual = manual.copy(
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

internal fun formatLutBatchError(result: LutBatchImportResult): String? {
    if (result.failures.isEmpty()) return null
    val shown = result.failures.take(3).joinToString("; ")
    val extra = result.failures.size - 3
    val summary = if (extra > 0) "$shown (+$extra more)" else shown
    return if (result.imported.isEmpty()) {
        if (result.failures.size == 1) result.failures.single()
        else "Failed to import ${result.failures.size} LUTs: $summary"
    } else {
        val noun = if (result.imported.size == 1) "LUT" else "LUTs"
        "Imported ${result.imported.size} $noun; ${result.failures.size} failed: $summary"
    }
}
