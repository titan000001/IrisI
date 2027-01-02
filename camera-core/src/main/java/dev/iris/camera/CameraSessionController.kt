package dev.iris.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Rational
import android.util.Size
import android.view.Display
import android.view.OrientationEventListener
import android.view.Surface
import android.view.SurfaceHolder
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex

internal const val VERIFY = "CAM_VERIFY"

class CameraSessionController(
    context: Context,
    private val renderer: RenderEngine? = null,
    gallery: MediaGallery? = null,
) : AutoCloseable {
    private val captures = CaptureBridge(renderer)
    private val manager = context.getSystemService(CameraManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = SessionEngine<Surface>(
        scope, deviceLock, CameraDiscovery(manager, context.getSystemService(AudioManager::class.java))::discover,
        CameraPreview(manager, context.mainExecutor, context.applicationContext, captures)::stream,
        log = { text ->
            text.chunked(2500).forEachIndexed { index, part -> Log.i(VERIFY, "[$index] $part") }
        },
        captures = captures,
        creativeStream = CreativeRecorder(context.applicationContext, manager, captures)::stream,
        videoStream = VideoRecorder(context.applicationContext, manager, captures)::stream,
    )
    private val media = gallery?.let { GalleryBridge(scope, engine.state, it) { msg -> Log.i(VERIFY, msg) } }
    private val store = SettingsStore(context.applicationContext.filesDir)
    private val preferences = MutableStateFlow(runCatching {
        val settings = store.load()
        // Earlier builds applied the preferred input in Compose after the first stream opened.
        val legacy = context.applicationContext.getSharedPreferences("viewfinder_audio", Context.MODE_PRIVATE)
        val name = legacy.all["preferred_input"] as? String
        if (name.isNullOrBlank()) settings else {
            val migrated = settings.copy(preferredAudioInput = settings.preferredAudioInput ?: name)
            runCatching { store.save(migrated) }
                .onSuccess { legacy.edit().remove("preferred_input").apply() }
                .onFailure { Log.w(VERIFY, "Audio preference migration deferred", it) }
            migrated
        }
    }.onFailure {
        Log.e(VERIFY, "Settings read failed", it)
    }.getOrDefault(AppSettings()))
    private val expanded = MutableStateFlow(preferences.value.expanded)
    private val failure = MutableStateFlow<String?>(null)
    private val saved = combine(preferences, failure) { settings, error -> settings to error }

    init {
        val value = preferences.value
        val mic = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        captures.jpegQuality = value.jpegQuality
        engine.preferences(if (mic) value else value.copy(mode = CameraMode.PHOTO), initial = true)
        Log.i(VERIFY, "Settings loaded $value")
    }

    private fun save(value: AppSettings) {
        try {
            store.save(value)
            val old = preferences.value
            preferences.value = value
            captures.jpegQuality = value.jpegQuality
            if (old.expanded != value.expanded) expanded.value = value.expanded
            engine.preferences(value)
            failure.value = null
            Log.i(VERIFY, "Settings saved $value")
        } catch (e: Exception) {
            failure.value = "Could not save settings"
            Log.e(VERIFY, "Settings write failed", e)
        }
    }
    private val pills = LensPillCache { Log.i(VERIFY, it) }
    private val presets = PresetCoordinator(scope, engine.state,
        PresetStore(context.applicationContext.filesDir, log = { Log.w(VERIFY, it) }),
        { engine.rememberedVideo }, engine::applyPreset) { message ->
        message.chunked(2500).forEach { Log.i(VERIFY, it) }
    }
    val state: StateFlow<CameraState> = combine(
        engine.state, media?.state ?: MutableStateFlow(GalleryState()), expanded, saved, presets.state,
    ) { camera, review, hud, snapshot, presets ->
        val (settings, error) = snapshot
        val all = settings.allLenses
        camera.copy(preferences = settings, settingsError = error, latestMedia = review.item, galleryError = review.error, telemetryExpanded = hud,
            showAllPhysicalLenses = all, lensPills = pills.get(camera, all),
            presets = presets.presets, presetBusy = presets.busy,
            presetError = presets.error)
    }.stateIn(scope, SharingStarted.Eagerly, engine.state.value)

    fun accept(intent: CameraIntent) {
        when (intent) {
            CameraIntent.Start -> {
                engine.start()
                media?.accept(CameraIntent.RefreshLatestMedia)
            }
            CameraIntent.Stop -> engine.stop()
            CameraIntent.CancelSelfTimer -> Unit // Activity owns the pending shutter.
            is CameraIntent.SwitchLens -> engine.select(intent.lensKey, intent.initialZoom)
            is CameraIntent.SetShowAllPhysicalLenses -> save(preferences.value.copy(allLenses = intent.show))
            is CameraIntent.SaveSettings -> if (!engine.state.value.busy) save(intent.value)
            is CameraIntent.SetTelemetryExpanded -> {
                expanded.value = intent.expanded
                Log.i(VERIFY, "HUD expanded=" + intent.expanded)
            }
            is CameraIntent.Preset -> presets.accept(intent)
            is CameraIntent.Gallery -> media?.accept(intent)
            is CameraIntent.AttachPreview -> engine.attach(intent.surface, intent.size, intent.token)
            is CameraIntent.DetachPreview -> engine.detach(intent.token)
            is CameraIntent.Control -> engine.control(intent)
            is CameraIntent.Capture -> engine.capture(intent)
            is CameraIntent.Video -> engine.video(intent)
            is CameraIntent.Look -> engine.look(intent)
            is CameraIntent.Monitoring -> engine.monitor(intent)
            is CameraIntent.Creative -> engine.creative(intent)
        }
    }

    override fun close() {
        scope.cancel()
    }

    private companion object {
        // An Activity can be recreated before its predecessor receives onClosed.
        val deviceLock = Mutex()
    }
}

/** Confined to a single preview stream. No seed or color transform crosses lens boundaries. */
internal class ManualRequests(
    private val lens: LensCapabilities,
    private val preview: PreviewSpec,
    private val sensor: Dimensions?,
    private val boundId: String?,
    private val parent: ManualCapabilities?,
    private val videoIntervalNs: Long? = null,
) {
    private val physical = boundId?.takeIf {
        lens.manual.run { physicalIso || physicalExposure || physicalFrameDuration }
    }

    fun builder(device: CameraDevice, template: Int, controls: ManualControls): CaptureRequest.Builder =
        if (controls.manualExposure && physical != null) device.createCaptureRequest(template, setOf(physical))
        else device.createCaptureRequest(template)

    private var latest: CaptureTelemetry? = null
    private val daylight = lens.manual.daylightGains
    private var autoGains: RggbGains? = null
    private var manualWb = false
    private var referenceFrames = 0
    private var autoSettled = false
    private var transform: ColorSpaceTransform? = null
    private var seededIso: Int? = null
    private var seededTime: Long? = null
    private var focusPoint: MeteringPoint? = null
    private var previewIntervalNs: Long? = null

    @Synchronized
    fun observe(result: CaptureResult, telemetry: CaptureTelemetry, routeConfirmed: Boolean) {
        latest = telemetry
        if (result[CaptureResult.CONTROL_AE_MODE] == CaptureResult.CONTROL_AE_MODE_ON) {
            previewIntervalNs = result[CaptureResult.SENSOR_FRAME_DURATION]
        }
        // Freeze gains and matrix across a dial drag, including late AUTO results.
        if (manualWb) return
        if (referenceFrames < 12) referenceFrames++
        if (!routeConfirmed || result[CaptureResult.CONTROL_AWB_MODE] != CaptureResult.CONTROL_AWB_MODE_AUTO) return
        telemetry.gains?.let { g ->
            if (g.red in 0.01f..64f && g.blue in 0.01f..64f && g.greenEven in 0.01f..64f &&
                g.greenOdd in 0.01f..64f) {
                val state = result[CaptureResult.CONTROL_AWB_STATE]
                autoSettled = state == CaptureResult.CONTROL_AWB_STATE_CONVERGED ||
                    state == CaptureResult.CONTROL_AWB_STATE_LOCKED
                autoGains = g
            }
        }
        val matrix = result[CaptureResult.COLOR_CORRECTION_TRANSFORM] ?: return
        if (matrix == transform) return
        // Reject broken HAL metadata (undefined rationals or a completely black output channel).
        for (row in 0..2) {
            var nonZero = false
            for (column in 0..2) {
                val value = matrix.getElement(column, row).toFloat()
                if (!value.isFinite()) return
                if (value != 0f) nonZero = true
            }
            if (!nonZero) return
        }
        transform = matrix
    }

    @Synchronized
    fun resolveExposure(controls: ManualControls): SeededExposure? = Manual3AMath.seed(controls.copy(
        iso = controls.iso ?: seededIso,
        exposureTimeNs = controls.exposureTimeNs ?: seededTime,
    ), latest, lens)

    /** Only still requests supply the configured stream timing floor. */
    @Synchronized
    fun apply(builder: CaptureRequest.Builder, controls: ManualControls, stillMinNs: Long? = null): Boolean = with(builder) {
        val requestedWb = controls.whiteBalance?.takeIf { lens.supportsManualWb }
        val nativeCct = Build.VERSION.SDK_INT >= 36 && lens.manual.colorTemperatureRange != null
        // New streams retry after Auto frames. Bound startup even on HALs that omit
        // AWB state or gains, so a pending WB cannot indefinitely hold exposure or focus.
        if (requestedWb != null && !nativeCct && lens.manual.supportsAutoWb &&
            !autoSettled && referenceFrames < 12) return false
        val reference = autoGains ?: daylight
        val wb = requestedWb?.takeIf { nativeCct || reference != null }
        if (requestedWb != null && wb == null) Log.w(VERIFY,
            "Manual WB key=" + lens.key + " unavailable, no valid gain reference, keeping Auto")
        if (controls.manualExposure) {
            // Freeze the measured companion for the entire dial drag, including unrelated edits.
            val pair = resolveExposure(controls) ?: return false
            if (stillMinNs == null) {
                seededIso = pair.iso.takeIf { controls.iso == null }
                seededTime = pair.exposureTimeNs.takeIf { controls.exposureTimeNs == null }
            }
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            val exposure = when {
                stillMinNs != null -> pair.exposureTimeNs
                videoIntervalNs != null -> minOf(pair.exposureTimeNs, videoIntervalNs)
                else -> Manual3AMath.previewTime(pair.exposureTimeNs, previewIntervalNs,
                    requireNotNull(lens.exposureTimeRangeNs))
            }
            // Keep the logical request legal even when the physical camera has a wider range.
            set(CaptureRequest.SENSOR_SENSITIVITY, parent?.isoRange?.let { pair.iso.coerceIn(it) } ?: pair.iso)
            val logicalExposure = parent?.exposureTimeRangeNs?.let { exposure.coerceIn(it) } ?: exposure
            set(CaptureRequest.SENSOR_EXPOSURE_TIME, logicalExposure)
            if (physical != null) {
                if (lens.manual.physicalIso) setPhysicalCameraKey(CaptureRequest.SENSOR_SENSITIVITY, pair.iso, physical)
                if (lens.manual.physicalExposure) setPhysicalCameraKey(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure, physical)
            }
            if (stillMinNs != null || videoIntervalNs != null) {
                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, null)
                val duration = maxOf(stillMinNs ?: requireNotNull(videoIntervalNs), exposure, logicalExposure)
                set(CaptureRequest.SENSOR_FRAME_DURATION, duration)
                if (physical != null && lens.manual.physicalFrameDuration) {
                    setPhysicalCameraKey(CaptureRequest.SENSOR_FRAME_DURATION, duration, physical)
                }
            }
        } else {
            if (stillMinNs == null) {
                seededIso = null
                seededTime = null
            }
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            if (lens.supportsEv) set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, controls.evSteps)
        }
        if (lens.supportsAeLock) set(CaptureRequest.CONTROL_AE_LOCK, controls.aeLocked)
        if (lens.flashAvailable) {
            set(
                CaptureRequest.FLASH_MODE,
                if (controls.torchEnabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF,
            )
        }

        // An AE-only tap during AF lock must leave the active focus mode and region alone.
        if (!controls.afLocked) focusPoint = controls.meteringPoint?.takeIf { controls.hasFocusTap() }
        when {
            controls.focusDistance != null && lens.supportsManualFocus -> {
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                set(CaptureRequest.LENS_FOCUS_DISTANCE, controls.focusDistance)
            }
            lens.manual.supportsAutoAf && (focusPoint != null || !lens.manual.supportsContinuousAf) ->
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
            lens.manual.supportsContinuousAf ->
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        if (lens.supportsAfLock) set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)

        if (stillMinNs == null) {
            if (manualWb && wb == null) {
                referenceFrames = 0
                autoSettled = false
                autoGains = null
                transform = null
            }
            manualWb = wb != null
        }
        if (wb != null) {
            set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            if (Build.VERSION.SDK_INT >= 36 && lens.manual.colorTemperatureRange != null) {
                set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_CCT)
                set(CaptureRequest.COLOR_CORRECTION_COLOR_TEMPERATURE, wb.kelvin)
                set(CaptureRequest.COLOR_CORRECTION_COLOR_TINT, wb.tint)
            } else {
                set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
                val base = requireNotNull(reference)
                val gains = Manual3AMath.vector(wb, base)
                set(CaptureRequest.COLOR_CORRECTION_GAINS, gains)
                Log.i(VERIFY, "Manual WB key=" + lens.key + " source=" + (if (autoGains != null) "AUTO" else "D55") +
                    " reference=$base settled=$autoSettled frames=$referenceFrames requested=$wb gains=$gains")
                set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, transform ?: identity)
            }
        } else if (lens.manual.supportsAutoWb) {
            set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
        }

        val tap = controls.meteringPoint
        if (sensor != null) {
            // HAL zoom already defines post-zoom coordinates. Undo only the additional
            // video crop visible when the tap was made, even if zoom changes during AF.
            if (tap != null && !controls.manualExposure && !controls.aeLocked && lens.maxAeRegions > 0) {
                Manual3AMath.metering(tap, preview, sensor, tap.videoZoom)?.let { region ->
                    set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
                }
            }
            focusPoint?.let { Manual3AMath.metering(it, preview, sensor, it.videoZoom) }?.let { region ->
                set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
            }
        }
        true
    }

    private fun ManualControls.hasFocusTap() =
        meteringPoint != null && focusDistance == null && lens.maxAfRegions > 0

    /** Triggers go on single captures only. Repeating START would continuously restart the scan. */
    fun triggers(previous: ManualControls?, next: ManualControls): List<Int> {
        if (!lens.supportsAfLock) return emptyList()
        val hadTrigger = previous != null && (previous.hasFocusTap() || previous.afLocked)
        val needsTrigger = next.hasFocusTap() || next.afLocked
        val retarget = !next.afLocked && next.hasFocusTap() && previous?.meteringPoint != next.meteringPoint
        return buildList {
            if (hadTrigger && (!needsTrigger || retarget)) add(CaptureRequest.CONTROL_AF_TRIGGER_CANCEL)
            // Locking after a tap still requires a START edge so the HAL transitions its
            // AF state to FOCUSED_LOCKED. Unlocking is handled by the CANCEL edge above.
            if (needsTrigger && (!hadTrigger || retarget || (next.afLocked && previous?.afLocked != true))) {
                add(CaptureRequest.CONTROL_AF_TRIGGER_START)
            }
        }
    }

    private val identity by lazy {
        ColorSpaceTransform(Array(9) { Rational(if (it % 4 == 0) 1 else 0, 1) })
    }
}

/** A callback can only publish to the stream which registered it. */
internal class CaptureBridge(val renderer: RenderEngine? = null) {
    @Volatile var preferredCapture = CaptureStatus()
    @Volatile var looks = LookSettings()
    @Volatile var monitoring = MonitoringSettings()
    @Volatile var jpegQuality = 98
    @Volatile var preferRawPreview = true
    @Volatile var lockAeOnRecord = false
    @Volatile var lockAfOnRecord = false
    @Volatile var lockAwbOnRecord = false
    @Volatile var videoStabilization = VideoStabilizationMode.OFF
    lateinit var histogram: (HistogramData) -> Unit
    private var owner: StillSession? = null
    // Only remember a confirmed DngCreator rejection for this controller lifetime.
    // Other routes and non-DNG uses of the same RAW stream stay available.
    private val rejectedDng = mutableSetOf<Pair<String, LensRoute>>()
    @Synchronized fun canWriteDng(key: String, route: LensRoute) = (key to route) !in rejectedDng
    @Synchronized fun rejectDng(key: String, route: LensRoute) {
        rejectedDng.add(key to route)
    }
    lateinit var publish: (CaptureStatus) -> Unit

    @Synchronized fun attach(session: StillSession, status: CaptureStatus) {
        owner = session
        publish(status)
    }

    @Synchronized fun detach(session: StillSession) {
        if (session === owner) owner = null
    }

    @Synchronized fun report(session: StillSession, status: CaptureStatus) {
        if (session === owner) publish(status)
    }

    @Synchronized fun send(intent: CameraIntent.Capture) {
        owner?.accept(intent)
    }

    @Synchronized fun remember(session: StillSession, intent: CameraIntent.Capture) {
        if (session !== owner) return
        preferredCapture = preferredCapture.run {
            when (intent) {
                is CameraIntent.SetCaptureMode -> copy(mode = intent.mode)
                is CameraIntent.SetBurstLimit -> copy(burstLimit = intent.limit)
                is CameraIntent.SetBurstBracketEvStep -> copy(burstBracketEvStep = intent.evStep)
                else -> this
            }
        }
    }
}

/** One set of readers per configured stream. Request submission is serialized off the UI
 * thread. Each slot covers the whole interval from submission through file publication. */
internal class StillSession(
    private val context: Context,
    manager: CameraManager,
    private val route: LensRoute,
    private val lens: LensCapabilities,
    preview: PreviewSpec,
    private val surface: Surface,
    private val captures: CaptureBridge,
    raw: Boolean,
    jpeg: Boolean,
    private val rawView: RawPhotoPreview? = null,
) : AutoCloseable {
    private val queue = Dispatchers.IO.limitedParallelism(1).asExecutor()
    private val timeout = Handler(Looper.getMainLooper())
    private val physicalId = (route as? LensRoute.LogicalPhysicalSurface)?.physicalId
    private val chars = manager.getCameraCharacteristics(physicalId ?: route.cameraId)
    private val logical = if (physicalId != null) manager.getCameraCharacteristics(route.cameraId) else chars
    private val streams = chars[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]
    private val keys = logical.availableCaptureRequestKeys.toSet()
    private val rotation = object : OrientationEventListener(context) {
        @Volatile var degrees: Int? = null
        override fun onOrientationChanged(orientation: Int) {
            if (orientation != ORIENTATION_UNKNOWN) degrees = ((orientation + 45) / 90 * 90) % 360
        }
    }
    private val sensorOrientation = chars[CameraCharacteristics.SENSOR_ORIENTATION] ?: preview.sensorOrientation
    private val stills = mutableMapOf<Int, Output>()
    private data class Output(val config: OutputConfiguration, val writer: DngCaptureWriter, val size: Dimensions)
    private fun outputSize(mode: CaptureMode) =
        stills[if (mode == CaptureMode.CLEAN_JPEG) ImageFormat.JPEG else ImageFormat.RAW_SENSOR]?.size
    val outputs: List<OutputConfiguration> get() = stills.values.map { it.config }
    val previewTarget: Surface get() = if (rawView == null) surface else
        requireNotNull(stills.getValue(ImageFormat.RAW_SENSOR).config.surface)

    fun previewResult(result: TotalCaptureResult) {
        if (rawView == null || closed) return
        val metadata = if (physicalId == null) result else result.physicalResult(route) ?: return
        stills.getValue(ImageFormat.RAW_SENSOR).writer.preview(metadata)
    }

    private var minFrameNs = runCatching {
        streams?.getOutputMinFrameDuration(SurfaceHolder::class.java, Size(preview.size.width, preview.size.height))
    }.getOrNull() ?: 0L

    @Volatile private var closed = false
    @Volatile private var status = CaptureStatus()
    @Volatile var lastFrameNumber = -1L
        private set
    val inFlight get() = status.inFlight
    private lateinit var session: CameraCaptureSession
    private lateinit var requests: ManualRequests
    private lateinit var controls: StateFlow<ManualControls>
    private lateinit var executor: Executor
    private var outstanding = 0
    private var burstBytes = 0L
    private var bracketBase: ManualControls? = null
    private var bracketReference: SeededExposure? = null
    private var bracketRotation: Int? = null
    private var metering: BracketMetering? = null
    private var failures = 0
    private var dngRejected = !captures.canWriteDng(lens.key, route)
    private val awaiting = mutableSetOf<Frame>()

    init {
        try {
            if (sensorOrientation != null && raw && lens.rawSensorSupported &&
                chars[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES]?.contains(
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true) {
                RawSensorGeometry.select(chars)?.let { add(ImageFormat.RAW_SENSOR, it, if (rawView == null) 4 else 6) }
            }
            if (sensorOrientation != null && jpeg && lens.jpegSupported) {
                streams?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
                    ?.let { add(ImageFormat.JPEG, Dimensions(it.width, it.height), 2) }
            }
        } catch (error: Exception) {
            stills.values.forEach { it.writer.close() }
            throw error
        }
    }

    private fun add(format: Int, size: Dimensions, capacity: Int) {
        val duration = streams?.getOutputMinFrameDuration(format, Size(size.width, size.height)) ?: 0L
        minFrameNs = maxOf(minFrameNs, duration)
        val reader = ImageReader.newInstance(size.width, size.height, format, capacity)
        try {
            val config = OutputConfiguration(reader.surface).apply {
                physicalId?.let { setPhysicalCameraId(it) }
                if (rawView != null && format == ImageFormat.RAW_SENSOR && Build.VERSION.SDK_INT >= 33) {
                    setTimestampBase(OutputConfiguration.TIMESTAMP_BASE_SENSOR)
                }
            }
            val writer = DngCaptureWriter(context, reader, chars, captures,
                { saved -> queue.execute { finish(saved, null) } },
                { reason -> queue.execute { finish(null, reason) } },
                { reason -> queue.execute {
                    captures.rejectDng(lens.key, route)
                    dngRejected = true
                    finish(null, reason)
                } },
                rawView.takeIf { format == ImageFormat.RAW_SENSOR })
            stills[format] = Output(config, writer, size)
            Log.i(VERIFY, "Still output camera=${route.cameraId} bound=$physicalId format=$format size=$size minNs=$duration")
        } catch (error: Exception) {
            reader.close()
            throw error
        }
    }

    private lateinit var pausePreview: () -> Unit
    private lateinit var resumePreview: () -> Unit

    fun start(session: CameraCaptureSession, requests: ManualRequests, controls: StateFlow<ManualControls>,
              executor: Executor, pausePreview: () -> Unit, resumePreview: () -> Unit) {
        this.pausePreview = pausePreview
        this.resumePreview = resumePreview
        this.session = session
        this.requests = requests
        this.controls = controls
        this.executor = executor
        val dng = ImageFormat.RAW_SENSOR in stills && !dngRejected
        val modes = buildSet {
            if (dng) add(CaptureMode.RAW_DNG)
            if (ImageFormat.JPEG in stills) add(CaptureMode.CLEAN_JPEG)
            if (dng) add(CaptureMode.RAW_BURST)
        }
        if (modes.isNotEmpty() && rotation.canDetectOrientation()) rotation.enable()
        val preferred = captures.preferredCapture
        val mode = preferred.mode.takeIf { it in modes } ?: modes.firstOrNull() ?: CaptureMode.RAW_DNG
        val step = preferred.burstBracketEvStep.takeIf {
            CaptureMode.RAW_BURST in modes && it in BurstOptions.evSteps && BurstCoordinator.supported(controls.value, lens)
        } ?: 0f
        status = CaptureStatus(mode = mode, availableModes = modes, outputSize = outputSize(mode).takeIf { mode in modes },
            error = if (modes.isEmpty() && dngRejected) "DNG unavailable. Camera metadata is incomplete." else null,
            burstLimit = preferred.burstLimit.takeIf { it in BurstOptions.limits }, burstBracketEvStep = step)
        if (preferred.mode != mode || step != preferred.burstBracketEvStep) {
            Log.i(VERIFY, "Still route adapted key=${lens.key} mode=${preferred.mode}->$mode " +
                "bracket=${preferred.burstBracketEvStep}->$step")
        }
        captures.attach(this, status)
        Log.i(VERIFY, "Still session key=${lens.key} modes=$modes minFrameNs=$minFrameNs")
    }

    private fun update(next: CaptureStatus) = synchronized(captures) {
        status = next
        captures.report(this, next)
    }

    // CaptureBridge serializes acceptance with publication. Reserve the shutter before
    // returning to the caller so a second tap cannot switch sessions underneath it.
    fun accept(intent: CameraIntent.Capture) {
        if (closed || status.availableModes.isEmpty()) return
        when (intent) {
            is CameraIntent.SetBurstLimit -> if (!inFlight && status.mode == CaptureMode.RAW_BURST) {
                captures.remember(this, intent)
                update(status.copy(burstLimit = intent.limit))
            }
            is CameraIntent.SetBurstBracketEvStep -> if (!inFlight && status.mode == CaptureMode.RAW_BURST) {
                if (intent.evStep == 0f || BurstCoordinator.supported(controls.value, lens)) {
                    captures.remember(this, intent)
                    update(status.copy(burstBracketEvStep = intent.evStep))
                }
            }
            is CameraIntent.SetCaptureMode -> if (!inFlight && intent.mode in status.availableModes) {
                captures.remember(this, intent)
                if (intent.mode != status.mode) update(status.copy(mode = intent.mode, outputSize = outputSize(intent.mode),
                    burstFrameCount = 0, error = null, lastSavedPath = null, dimensions = null, iso = null,
                    exposureTimeNs = null, activePhysicalId = null))
            }
            CameraIntent.StopBurst -> if (status.bursting) queue.execute {
                if (closed || !status.bursting) return@execute
                update(status.copy(bursting = false))
                metering?.cancel()
            }
            CameraIntent.CaptureStill, CameraIntent.StartBurst -> {
                val burst = intent == CameraIntent.StartBurst
                if (inFlight || burst != (status.mode == CaptureMode.RAW_BURST)) return
                val base = controls.value
                BurstCoordinator.rejectUnsupportedBracket(status, base, lens)?.let { rejected ->
                    Log.w(VERIFY, "Burst cancelled before capture: bracket unavailable key=${lens.key}")
                    update(rejected)
                    return
                }
                update(status.copy(inFlight = true, bursting = burst, burstFrameCount = 0, error = null))
                queue.execute { begin(base, burst) }
            }
        }
    }

    private fun begin(base: ManualControls, burst: Boolean) {
        if (closed) return
        bracketBase = if (burst && status.burstBracketEvStep != 0f) {
            if (base.manualExposure) {
                val pair = requests.resolveExposure(base)
                if (pair == null) {
                    update(status.copy(inFlight = false, bursting = false, error = "Missing exposure measurement"))
                    return
                }
                base.copy(iso = pair.iso, exposureTimeNs = pair.exposureTimeNs)
            } else base
        } else null
        failures = 0
        burstBytes = 0L
        bracketReference = null
        bracketRotation = null
        pump()
    }

    private fun pump() {
        while (!closed && inFlight) {
            val latest = bracketBase ?: controls.value
            if (status.mode == CaptureMode.RAW_BURST) {
                if (!BurstCoordinator.canSubmit(status, outstanding, latest)) return
            } else if (outstanding > 0) return
            outstanding++
            try {
                val offset = if (bracketBase == null) null else status.burstBracketSequence.let {
                    it[status.burstFrameCount % it.size]
                }
                // For an automatic bracket, let AE expose the base. Derive the other
                // frames from that actual still, avoiding post-RAW boost and AE compensation limits.
                val reference = bracketReference
                val seed = if (offset != null && offset != 0f && !latest.manualExposure &&
                    lens.supportsManualExposure && reference != null) {
                    latest.copy(iso = reference.iso.coerceIn(requireNotNull(lens.isoRange)),
                        exposureTimeNs = reference.exposureTimeNs.coerceIn(requireNotNull(lens.exposureTimeRangeNs)),
                        aeLocked = false, evSteps = 0)
                } else latest
                val shot = if (offset == null) latest else BurstCoordinator.bracket(seed, offset, lens)
                if (seed !== latest) {
                    Log.i(VERIFY, "AEB measured base=$reference requestedEvOffset=$offset " +
                        "targetIso=" + shot.iso + " targetExposureNs=" + shot.exposureTimeNs)
                }
                if (offset != null && !shot.manualExposure) {
                    val meter = BracketMetering(shot, offset)
                    metering = meter
                    meter.start()
                    return
                }
                submit(shot, offset)
            } catch (error: Exception) {
                Log.e(VERIFY, "Still submission failed", error)
                metering?.release()
                finish(null, "Capture request failed")
                return
            }
        }
    }

    /** A compensated still may use the previous AE solution. Let the sensor settle
     * first. Metering frames follow the preview path and never enter the disk queue. */
    private inner class BracketMetering(val shot: ManualControls, val offset: Float) :
        CameraCaptureSession.CaptureCallback(), Runnable {
        private var frames = 0
        private var settledFrames = 0

        fun start() {
            val request = requests.builder(session.device, CameraDevice.TEMPLATE_PREVIEW, shot).apply {
                addTarget(previewTarget)
                rawView?.configure(this)
                if (route is LensRoute.LogicalZoomRatio && Build.VERSION.SDK_INT >= 30) {
                    set(CaptureRequest.CONTROL_ZOOM_RATIO, route.ratio)
                }
                check(requests.apply(this, shot))
            }.build()
            pausePreview()
            session.setSingleRepeatingRequest(request, executor, this)
            timeout.postDelayed(this, 2_500L)
        }

        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest,
                                        result: TotalCaptureResult) = queue.execute {
            previewResult(result)
            if (metering !== this || closed) return@execute
            frames++
            val ae = result[CaptureResult.CONTROL_AE_STATE]
            val ev = result[CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION]
            val settled = ae == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                ae == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED || ae == CaptureResult.CONTROL_AE_STATE_LOCKED
            settledFrames = if (ev == shot.evSteps && settled) settledFrames + 1 else 0
            if (settledFrames >= 2) {
                Log.i(VERIFY, "AEB metered requestedEvOffset=$offset compensation=$ev frames=$frames aeState=$ae " +
                    "fps=${result[CaptureResult.CONTROL_AE_TARGET_FPS_RANGE]} " +
                    "iso=${result[CaptureResult.SENSOR_SENSITIVITY]} exposureTimeNs=${result[CaptureResult.SENSOR_EXPOSURE_TIME]} " +
                    "postRawBoost=${result[CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST]}")
                capture()
            }
        }

        override fun run() = queue.execute {
            if (metering !== this || closed) return@execute
            Log.w(VERIFY, "AEB convergence unconfirmed evOffset=$offset frames=$frames")
            if (frames == 0) {
                release()
                finish(null, "No bracket metering frames")
            } else capture()
        }

        private fun capture() {
            try {
                submit(shot, offset)
            } catch (error: Exception) {
                Log.e(VERIFY, "Bracket submission failed evOffset=$offset", error)
                finish(null, "Bracket request failed")
            } finally {
                release()
            }
        }

        fun release() {
            metering = null
            timeout.removeCallbacks(this)
            if (!closed) resumePreview()
        }

        fun cancel() {
            release()
            // A pending AE transition has no submitted still or writer callback to drain.
            outstanding--
            update(status.copy(inFlight = false, bursting = false))
            logBurstSummary(status)
        }
    }

    private fun orientation(): Int {
        val device = rotation.degrees ?: run {
            val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            (360 - (display?.rotation ?: Surface.ROTATION_0) * 90) % 360
        }
        return (requireNotNull(sensorOrientation) + (if (lens.facing == Facing.FRONT) -device else device) + 360) % 360
    }

    private fun CaptureRequest.Builder.cleanJpeg(degrees: Int, quality: Int) {
        if (CaptureRequest.JPEG_ORIENTATION in keys) set(CaptureRequest.JPEG_ORIENTATION, degrees)
        if (CaptureRequest.JPEG_QUALITY in keys) set(CaptureRequest.JPEG_QUALITY, quality.toByte())
        val edge = chars[CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES]
        if (CaptureRequest.EDGE_MODE in keys && edge?.contains(CaptureRequest.EDGE_MODE_OFF) == true) {
            set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF)
        }
        val noise = chars[CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES] ?: return
        if (CaptureRequest.NOISE_REDUCTION_MODE in keys) {
            listOf(CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL, CaptureRequest.NOISE_REDUCTION_MODE_FAST,
                CaptureRequest.NOISE_REDUCTION_MODE_OFF).firstOrNull { it in noise }
                ?.let { set(CaptureRequest.NOISE_REDUCTION_MODE, it) }
        }
    }

    private fun submit(next: ManualControls, evOffset: Float? = null) {
        val jpeg = status.mode == CaptureMode.CLEAN_JPEG
        val jpegSettings = if (jpeg) JpegSettings(captures.looks, captures.jpegQuality) else null
        val output = stills.getValue(if (jpeg) ImageFormat.JPEG else ImageFormat.RAW_SENSOR)
        // A bracket is merged as a set. Keep the base frame's orientation through the
        // exposure sequence, even if the phone moves or crosses a quadrant boundary.
        if (evOffset == 0f) bracketRotation = orientation()
        val degrees = if (evOffset == null) orientation() else checkNotNull(bracketRotation)
        val builder = requests.builder(session.device, CameraDevice.TEMPLATE_STILL_CAPTURE, next).apply {
            addTarget(output.config.surface!!)
            if (rawView == null) addTarget(surface)
            if (route is LensRoute.LogicalZoomRatio && Build.VERSION.SDK_INT >= 30) {
                set(CaptureRequest.CONTROL_ZOOM_RATIO, route.ratio)
            }
            check(requests.apply(this, next, minFrameNs)) { "Missing exposure measurement" }
            if (CaptureRequest.CONTROL_ENABLE_ZSL in keys) set(CaptureRequest.CONTROL_ENABLE_ZSL, false)
            if (jpegSettings != null) cleanJpeg(degrees, jpegSettings.quality)
        }
        val request = builder.build()
        val bound = physicalId?.takeIf { next.manualExposure }
        val exposure = if (bound != null && lens.manual.physicalExposure)
            builder.getPhysicalCameraKey(CaptureRequest.SENSOR_EXPOSURE_TIME, bound)
            else request[CaptureRequest.SENSOR_EXPOSURE_TIME].takeIf { next.manualExposure }
        val iso = if (bound != null && lens.manual.physicalIso)
            builder.getPhysicalCameraKey(CaptureRequest.SENSOR_SENSITIVITY, bound)
            else request[CaptureRequest.SENSOR_SENSITIVITY].takeIf { next.manualExposure }
        val ns = exposure ?: 0L
        val duration = request[CaptureRequest.SENSOR_FRAME_DURATION] ?: 0L
        val details = "requestedEvOffset=$evOffset requestedExposureTimeNs=$exposure requestedIso=$iso " +
            "requestedCompensation=${request[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION]}"
        Log.i(VERIFY, "Still request mode=${status.mode} $details logicalIso=${request[CaptureRequest.SENSOR_SENSITIVITY]} " +
            "exposureTimeNs=${request[CaptureRequest.SENSOR_EXPOSURE_TIME]} durationNs=$duration orientation=$degrees " +
            "zsl=${request[CaptureRequest.CONTROL_ENABLE_ZSL]} bound=$physicalId")
        if (next.manualExposure) {
            check(ns > 0L && duration >= maxOf(ns, request[CaptureRequest.SENSOR_EXPOSURE_TIME] ?: 0L)) {
                "Invalid manual exposure or frame duration"
            }
        }
        val callback = Frame(output.writer, degrees, ns, details, evOffset, jpegSettings)
        output.writer.imageWaitMs = callback.waitMs
        if (callback.longExposure) pausePreview()
        try {
            session.captureSingleRequest(request, executor, callback)
        } catch (e: Exception) {
            if (callback.longExposure && !closed) resumePreview()
            throw e
        }
        awaiting.add(callback)
        if (callback.longExposure) {
            // Some HALs deliver onCaptureStarted late. Show the requested duration as soon
            // as submission succeeds, throughout the interval where preview is paused.
            update(status.copy(longExposureProgress = LongExposureProgress(true, ns)))
        }
        timeout.postDelayed(callback, callback.waitMs)
    }

    private inner class Frame(
        val writer: DngCaptureWriter, val degrees: Int, val exposureNs: Long, val details: String,
        val evOffset: Float?, val jpegSettings: JpegSettings?,
    ) : CameraCaptureSession.CaptureCallback(), Runnable {
        val longExposure = exposureNs > 500_000_000L
        val waitMs = RawCaptureLifecycle.timeoutMs(exposureNs)
        private var startedFrame: Long? = null

        override fun onCaptureStarted(session: CameraCaptureSession, request: CaptureRequest, timestamp: Long, frameNumber: Long) {
            queue.execute {
                if (closed || this !in awaiting) return@execute
                startedFrame = frameNumber
                if (longExposure) {
                    Log.i(VERIFY, "Long exposure started frame=$frameNumber timestampNs=$timestamp $details")
                }
            }
        }

        private fun complete(block: () -> Unit) = queue.execute {
            if (!awaiting.remove(this)) return@execute
            timeout.removeCallbacks(this)
            if (longExposure && !closed) {
                update(status.copy(longExposureProgress = LongExposureProgress()))
                resumePreview()
            }
            block()
        }

        fun failed(reason: String, frame: Long? = startedFrame) {
            Log.e(VERIFY, "Still failure reason=$reason frameNumber=$frame bound=$physicalId $details " +
                "actualExposureTimeNs=null actualIso=null")
            finish(null, reason)
        }

        override fun run() = complete { failed("Capture timed out after ${waitMs}ms") }
        override fun onCaptureSequenceAborted(session: CameraCaptureSession, sequenceId: Int) =
            complete { failed("Capture aborted sequenceId=$sequenceId") }
        override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) =
            complete {
                failed("CaptureFailure reason=${failure.reason} sequenceId=${failure.sequenceId} " +
                    "imageCaptured=${failure.wasImageCaptured()}", failure.frameNumber)
            }

        @Suppress("DEPRECATION")
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) = complete {
            lastFrameNumber = result.frameNumber
            val active = if (Build.VERSION.SDK_INT >= 29) result[CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID] else null
            val measured = if (physicalId == null) result else if (Build.VERSION.SDK_INT >= 31) {
                result.physicalCameraTotalResults[physicalId]
            } else result.physicalCameraResults[physicalId]
            if (measured == null) {
                failed("Camera did not report physical metadata", result.frameNumber)
            } else {
                val observed = physicalId ?: active ?: route.cameraId.takeIf {
                    route is LensRoute.DirectOpen && lens.logicalId != route.cameraId
                }
                val time = measured[CaptureResult.SENSOR_EXPOSURE_TIME]
                val iso = measured[CaptureResult.SENSOR_SENSITIVITY]
                val duration = measured[CaptureResult.SENSOR_FRAME_DURATION]
                val sensorEv = if (evOffset == null) null else {
                    val sample = if (iso != null && iso > 0 && time != null && time > 0) SeededExposure(iso, time) else null
                    if (evOffset == 0f) bracketReference = sample
                    BurstCoordinator.sensorEv(bracketReference, sample)
                }
                Log.i(VERIFY, "Still TotalCaptureResult frame=${result.frameNumber} active=$active output=$observed " +
                    "$details sensorEvOffset=$sensorEv compensation=${result[CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION]} " +
                    "fps=${result[CaptureResult.CONTROL_AE_TARGET_FPS_RANGE]} postRawBoost=${measured[CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST]} " +
                    "iso=$iso exposureTimeNs=$time durationNs=$duration ae=${measured[CaptureResult.CONTROL_AE_MODE]} " +
                    "edge=${measured[CaptureResult.EDGE_MODE]} noise=${measured[CaptureResult.NOISE_REDUCTION_MODE]}")
                if (duration != null && time != null && duration < time) {
                    Log.w(VERIFY, "HAL frame duration $duration below exposure $time frame=${result.frameNumber}")
                }
                if (jpegSettings != null) {
                    Log.i(VERIFY, "JPEG quality requested=" + jpegSettings.quality +
                        " reported=" + result[CaptureResult.JPEG_QUALITY] + " frame=" + result.frameNumber)
                }
                writer.result(measured, degrees, observed, waitMs, jpegSettings)
            }
        }
    }

    private fun finish(saved: SavedCapture?, error: String?) {
        outstanding--
        val burst = status.mode == CaptureMode.RAW_BURST
        var next = status
        if (saved != null) {
            burstBytes += saved.bytes
            next = next.copy(lastSavedPath = saved.path, dimensions = saved.dimensions, iso = saved.iso,
                exposureTimeNs = saved.exposureTimeNs, activePhysicalId = saved.activePhysicalId,
                burstFrameCount = if (burst) next.burstFrameCount + 1 else 0)
        } else {
            failures++
            Log.e(VERIFY, "Still dropped: $error")
            next = next.copy(bursting = false, error = error)
        }
        val more = BurstCoordinator.needsMore(next) && !closed
        // Drain any already submitted burst frames before changing the format.
        // Never relabel the failed shot as a JPEG or silently take another picture.
        if (burst && !more && outstanding == 0) logBurstSummary(next)
        if (dngRejected && next.mode != CaptureMode.CLEAN_JPEG && outstanding == 0) {
            val jpeg = ImageFormat.JPEG in stills
            val modes = if (jpeg) setOf(CaptureMode.CLEAN_JPEG) else emptySet()
            val message = "DNG unavailable. Camera metadata is incomplete." +
                if (jpeg) " JPEG selected for the next shot." else ""
            next = next.copy(mode = if (jpeg) CaptureMode.CLEAN_JPEG else CaptureMode.RAW_DNG,
                availableModes = modes, outputSize = outputSize(CaptureMode.CLEAN_JPEG),
                burstBracketEvStep = 0f, error = message)
            Log.w(VERIFY, "DNG disabled key=" + lens.key + " bound=$physicalId modes=$modes")
        }
        update(next.copy(inFlight = more || outstanding > 0, bursting = more))
        if (more) pump()
    }

    private fun logBurstSummary(next: CaptureStatus) {
        val last = if (next.burstFrameCount == 0) "last=none" else
            "last=${next.lastSavedPath} dimensions=${next.dimensions} iso=${next.iso} " +
                "exposureTimeNs=${next.exposureTimeNs} activePhysicalId=${next.activePhysicalId}"
        Log.i(VERIFY, "Burst summary saved=${next.burstFrameCount} dropped=$failures bytes=$burstBytes $last")
    }

    override fun close() {
        closed = true
        captures.detach(this)
        rotation.disable()
        queue.execute {
            metering?.cancel()
            awaiting.forEach {
                timeout.removeCallbacks(it)
                it.failed("Session closed")
            }
            awaiting.clear()
            stills.values.forEach { it.writer.close() }
        }
    }
}
