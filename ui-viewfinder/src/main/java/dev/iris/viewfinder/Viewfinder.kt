package dev.iris.viewfinder

import android.content.Context
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.iris.camera.BurstOptions
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraPhase
import dev.iris.camera.CameraState
import dev.iris.camera.CameraTelemetry
import dev.iris.camera.CaptureMode
import dev.iris.camera.CaptureStatus
import dev.iris.camera.Dimensions
import dev.iris.camera.Facing
import dev.iris.camera.LensCapabilities
import dev.iris.camera.MediaPreviewLoader
import dev.iris.camera.MeteringPoint
import dev.iris.camera.PreviewSpec
import dev.iris.camera.RecordingPhase
import java.util.concurrent.atomic.AtomicLong

@Composable
fun Viewfinder(state: CameraState, onIntent: (CameraIntent) -> Unit, mediaLoader: MediaPreviewLoader? = null) {
    IrisTheme {
        CompositionLocalProvider(DialFeedback provides state.preferences.haptics) {
            ControlOrientation(state.uiRotationDegrees) { CameraLayout(state, onIntent, mediaLoader) }
        }
    }
}

@Composable
private fun CameraLayout(state: CameraState, onIntent: (CameraIntent) -> Unit, mediaLoader: MediaPreviewLoader?) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Bench.Void).safeDrawingPadding()) {
        val landscape = maxWidth > maxHeight && maxWidth >= 540.dp
        val panel = if (landscape) (maxWidth * 0.45f).coerceAtMost(360.dp) else 0.dp
        val lens = state.activeLens
        val video = state.mode == CameraMode.VIDEO
        val idle = state.video.phase == RecordingPhase.IDLE && !state.capture.inFlight && !state.capture.bursting
        var lutPreview by remember(state.selectedKey, state.mode, idle) { mutableStateOf<LutPreviewSession?>(null) }
        val previewingLut = lutPreview != null
        val issue = when (state.mode) {
            CameraMode.PHOTO -> state.capture.error
            CameraMode.VIDEO -> state.video.error
            else -> state.creative.error
        }
        val errors = listOfNotNull(state.message, issue, state.lookError, state.presetError, state.galleryError, state.settingsError)
        val status = buildList {
            addAll(errors)
            if (state.telemetryExpanded) {
                state.telemetry?.readout(lens)?.let { add(it) }
                if (video) state.video.readout()?.let { add(it) }
                if (state.mode.creative) state.creative.lastSavedPath?.let { add("Saved ${it.substringAfterLast('/')}") }
                if (state.mode == CameraMode.PHOTO) state.capture.savedReadout()?.let { add(it) }
            }
        }.joinToString("\n")
        Box(Modifier.fillMaxSize().padding(end = if (previewingLut) 0.dp else panel), contentAlignment = Alignment.Center) {
            state.preview?.let { Preview(it, state, onIntent) }
            val activeSession = lutPreview
            if (activeSession != null && activeSession.selectedLut != null) {
                Box(
                    Modifier.matchParentSize().pointerInput(activeSession.selectedLut) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            lutPreview = activeSession.copy(comparing = true)
                            onIntent(CameraIntent.SelectLut(null))
                            waitForUpOrCancellation()
                            val current = lutPreview
                            if (current != null) {
                                lutPreview = current.copy(comparing = false)
                                onIntent(CameraIntent.SelectLut(current.selectedLut))
                            }
                        }
                    },
                )
            }
        }
        val activeSession = lutPreview
        if (activeSession != null) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                LutPreviewTopBar(
                    session = activeSession,
                    onCancel = {
                        onIntent(CameraIntent.SelectLut(activeSession.initialLut))
                        if (activeSession.initialLut != null) onIntent(CameraIntent.SetLutBakeIn(activeSession.initialBake))
                        lutPreview = null
                    },
                    onApply = {
                        if (activeSession.comparing) onIntent(CameraIntent.SelectLut(activeSession.selectedLut))
                        lutPreview = null
                    },
                )
                LutPreviewBottomBar(
                    state = state,
                    session = activeSession,
                    onSelect = { lut ->
                        lutPreview = activeSession.copy(selectedLut = lut, comparing = false)
                        onIntent(CameraIntent.SelectLut(lut))
                    },
                    onCompareChange = { holding ->
                        lutPreview = activeSession.copy(comparing = holding)
                        onIntent(CameraIntent.SelectLut(if (holding) null else activeSession.selectedLut))
                    },
                    onToggleBake = { bake -> onIntent(CameraIntent.SetLutBakeIn(bake)) },
                    onImportSingle = {
                        lutPreview = null
                        onIntent(CameraIntent.PickLut)
                    },
                    onImportBatch = {
                        lutPreview = null
                        onIntent(CameraIntent.PickLuts)
                    },
                )
            }
            return@BoxWithConstraints
        }
        Column(Modifier.fillMaxSize().padding(end = panel), horizontalAlignment = Alignment.CenterHorizontally) {
            if (lens != null) {
                StatusBar(state, onIntent)
                MonitoringToolbar(state.monitoring, state.gpuAvailable, state.deviceLevel != null, onIntent)
                if ((video || state.gpuAvailable) && !state.mode.creative) {
                    LookPills(state, onIntent) {
                        lutPreview = LutPreviewSession(
                            initialLut = state.activeLut,
                            initialBake = state.lutBakeIn,
                            selectedLut = state.activeLut,
                        )
                    }
                }
            }
            if (video && lens != null) VideoPills(lens.video, state.video, onIntent)
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                val histogram = state.histogram?.takeIf { state.monitoring.showHistogram && state.gpuAvailable }
                if (histogram != null) LiveHistogram(histogram, Modifier.align(Alignment.TopEnd))
                if (status.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .padding(end = if (histogram != null) 140.dp else 0.dp)
                            .background(if (errors.isEmpty()) Color(0xC8050506) else Color(0xE62C110E))
                            .border(0.75.dp, if (errors.isEmpty()) Bench.HairlineStrong else Bench.Vermilion)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = if (errors.isEmpty()) Bench.Bone else Bench.Vermilion,
                            ),
                        )
                    }
                }
                val countdown = state.countdownSec
                if (countdown != null && countdown > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(92.dp)
                            .background(Color(0xD8050506), CircleShape)
                            .border(1.dp, Bench.Brass, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            countdown.toString(),
                            modifier = Modifier.orientedIcon(),
                            style = MaterialTheme.typography.displaySmall.copy(color = Bench.Brass),
                        )
                    }
                }
                val exposure = state.longExposureProgress
                if (exposure.active) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .background(Color(0xE0050506))
                            .border(0.75.dp, Bench.Brass)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            exposure.targetDurationNs.exposingLabel(),
                            style = MaterialTheme.typography.labelLarge.copy(color = Bench.Brass),
                        )
                    }
                }
            }
            if (video) AudioMeter(state.video.levels)
            LensSelector(state, onIntent)
            if (!landscape) Controls(state, onIntent, mediaLoader)
        }
        if (landscape) {
            Column(Modifier.width(panel).align(Alignment.CenterEnd)) {
                Controls(state, onIntent, mediaLoader)
            }
        }
    }
}

@Composable
private fun Controls(state: CameraState, onIntent: (CameraIntent) -> Unit, mediaLoader: MediaPreviewLoader?) {
    val lens = state.activeLens ?: return
    val streaming = state.phase == CameraPhase.STREAMING
    val captures = supportedCaptureModes(lens, state.capture)
    Column(
        Modifier.fillMaxWidth().background(Bench.Deck).pointerInput(Unit) { detectTapGestures { } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Hairline()
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (streaming && !state.mode.creative) ManualStrip(lens, state.controls, state.telemetry?.capture, onIntent)
            val modes = CameraMode.entries.filter { it == state.mode || lens.supportsMode(it, state.gpuAvailable) }
            if (modes.size > 1) {
                ModeSwitcher(state.mode, modes, !state.busy && !state.presetBusy, onIntent)
            }
            if (streaming && state.mode == CameraMode.PHOTO) {
                val supportsAeb = if (state.controls.manualExposure) lens.supportsManualExposure else lens.supportsEv
                CaptureOptions(captures, state.capture, supportsAeb, onIntent)
            }
        }
        if (state.mode.creative) CreativeControls(state, onIntent)
        if (!state.mode.creative || !state.creative.busy) {
            ShutterRow(state, onIntent, mediaLoader) {
                val ready = streaming && state.message == null && !state.presetBusy
                when (state.mode) {
                    CameraMode.PHOTO -> if (captures.isNotEmpty()) PhotoShutter(state.capture, captures, ready, onIntent)
                    CameraMode.VIDEO -> VideoShutter(state.video, ready, onIntent)
                    else -> StartCreative(state.mode, ready, onIntent)
                }
            }
        }
    }
}

private fun CaptureStatus.savedReadout(): String? {
    if (lastSavedPath == null || error != null || bursting || inFlight) return null
    val size = dimensions?.let { "${it.width}×${it.height}" }
    return listOfNotNull("Saved", size, iso?.let { "ISO $it" }, exposureTimeNs?.shutter()).joinToString("  ·  ")
}

private val CaptureMode.label: String get() = when (this) {
    CaptureMode.RAW_DNG -> "DNG"
    CaptureMode.CLEAN_JPEG -> "JPEG"
    CaptureMode.RAW_BURST -> "BURST"
}

private fun supportedCaptureModes(lens: LensCapabilities, status: CaptureStatus) =
    CaptureMode.entries.filter { mode ->
        mode in status.availableModes && when (mode) {
            CaptureMode.RAW_DNG, CaptureMode.RAW_BURST -> lens.rawSensorSupported
            CaptureMode.CLEAN_JPEG -> lens.jpegSupported
        }
    }

@Composable
private fun CaptureOptions(modes: List<CaptureMode>, status: CaptureStatus, supportsAeb: Boolean, send: (CameraIntent) -> Unit) {
    if (modes.isEmpty()) return
    val busy = status.bursting || status.inFlight
    val burstMode = status.mode == CaptureMode.RAW_BURST
    Column(
        Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (mode in modes) {
                IrisSegmentItem(
                    label = mode.label,
                    selected = mode == status.mode,
                    enabled = !busy,
                    compact = true,
                    minWidthDp = 56,
                ) { send(CameraIntent.SetCaptureMode(mode)) }
            }
        }
        if (burstMode && status.mode in modes) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val limit = status.burstLimit
                IrisPillButton("Limit: ${limit ?: "∞"}", "LIM ${limit ?: "∞"}", !busy, highlight = limit != null) {
                    send(CameraIntent.SetBurstLimit(BurstOptions.limits.nextAfter(limit)))
                }
                if (supportsAeb) {
                    val step = status.burstBracketEvStep
                    val value = if (step == 0f) "OFF" else "±${step.short()}"
                    IrisPillButton("AEB: $value", "AEB $value", !busy, highlight = step != 0f) {
                        send(CameraIntent.SetBurstBracketEvStep(BurstOptions.evSteps.nextAfter(step)))
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoShutter(status: CaptureStatus, modes: List<CaptureMode>, ready: Boolean, send: (CameraIntent) -> Unit) {
    val busy = status.bursting || status.inFlight
    val burstMode = status.mode == CaptureMode.RAW_BURST
    val action = when {
        status.bursting -> CameraIntent.StopBurst
        burstMode -> CameraIntent.StartBurst
        else -> CameraIntent.CaptureStill
    }
    val description = when {
        status.bursting -> "Stop RAW burst"
        burstMode -> "Start RAW burst"
        else -> "Capture ${status.mode.label}"
    }
    val enabled = status.bursting || (ready && !busy && status.mode in modes)
    val interaction = remember { MutableInteractionSource() }
    val innerSize by animateDpAsState(
        targetValue = if (status.bursting) 24.dp else 56.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "shutterSize",
    )
    val innerRadius by animateDpAsState(
        targetValue = if (status.bursting) 2.dp else 28.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "shutterRadius",
    )
    val ringColor by animateColorAsState(
        when {
            busy -> Bench.Brass
            enabled -> Bench.Bone
            else -> Bench.InkDim
        },
        label = "shutterRing",
    )
    val coreColor by animateColorAsState(
        when {
            status.bursting -> Bench.Vermilion
            busy -> Bench.Brass
            enabled -> Bench.Bone
            else -> Bench.Raised
        },
        label = "shutterCore",
    )
    Box(
        modifier = Modifier
            .size(74.dp)
            .pressScale(interaction)
            .clip(CircleShape)
            .border(2.dp, ringColor, CircleShape)
            .semantics { contentDescription = description }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button) {
                send(action)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(innerSize).background(coreColor, RoundedCornerShape(innerRadius)))
    }
}

@Composable
private fun ShutterRow(
    state: CameraState,
    send: (CameraIntent) -> Unit,
    mediaLoader: MediaPreviewLoader?,
    shutter: @Composable () -> Unit,
) {
    val still = state.capture
    val busy = state.busy
    var presetsOpen by remember(state.mode, busy) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp).sizeIn(minHeight = 76.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val item = state.latestMedia
            if (!busy && item != null && mediaLoader != null) ReviewButton(item, mediaLoader, state.galleryError, send)
            else if (still.bursting || (still.inFlight && still.mode == CaptureMode.RAW_BURST)) {
                Text("${still.burstFrameCount} SAVED", Modifier.orientedIcon(),
                    style = MaterialTheme.typography.labelLarge.copy(color = Bench.Brass))
            }
        }
        shutter()
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            when {
                busy && state.mode == CameraMode.VIDEO -> RecordingClock(state.video)
                busy -> {
                    val caption = when {
                        still.bursting -> "STOP"
                        still.mode == CaptureMode.RAW_BURST -> "FINISHING"
                        else -> "CAPTURING"
                    }
                    Text(caption, Modifier.orientedIcon(),
                        style = MaterialTheme.typography.labelSmall.copy(color = Bench.Brass, textAlign = TextAlign.Center))
                }
                else -> IrisPillButton(
                    title = "PRESET",
                    value = "PRESETS",
                    enabled = !state.presetBusy && state.phase == CameraPhase.STREAMING,
                ) { presetsOpen = true }
            }
        }
    }
    if (presetsOpen) PresetSheet(state, send) { presetsOpen = false }
}

private fun <T> List<T>.nextAfter(value: T) = this[(indexOf(value) + 1) % size]

private fun CameraTelemetry.readout(lens: LensCapabilities?): String {
    val focal = focalLengthMm?.let { "${it.short()} mm" } ?: "—"
    val zoom = zoomRatio?.let { "${it.short()}×" } ?: "—"
    val array = activeArray?.let { "${it.width}×${it.height}" } ?: "—"
    val output = outputPhysicalId?.takeIf { it != activePhysicalId }?.let { "Output $it  ·  " }.orEmpty()
    return "Camera $openedId  ·  Physical ${activePhysicalId ?: "—"}\n" + output +
        "$focal  ·  Zoom $zoom  ·  Sensor $array\n" + capture.readout(lens?.aeCompensationStep)
}

private fun Float.short() = toString().removeSuffix(".0")

@Composable
private fun Preview(spec: PreviewSpec, state: CameraState, onIntent: (CameraIntent) -> Unit) {
    val send by rememberUpdatedState(onIntent)
    val host = LocalView.current
    val rotation = remember(host, LocalConfiguration.current) {
        when (host.display?.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }
    val sensor = spec.sensorOrientation
    val display = if (spec.facing == Facing.FRONT) -rotation else rotation
    val swap = sensor != null && (sensor - display) % 180 != 0
    val size = spec.size
    val (w, h) = spec.framing
    val ratio = if (swap) h.toFloat() / w else w.toFloat() / h
    Box(Modifier.aspectRatio(ratio)) {
        key(size) {
            AndroidView(
                factory = { context -> PreviewSurface(context, size) { send(it) } },
                modifier = Modifier.matchParentSize(),
                onReset = null,
                onRelease = { it.dispose() },
            )
        }
        val lens = state.activeLens ?: return@Box
        MonitoringOverlays(state.monitoring, state.deviceLevel, state.uiRotationDegrees, Modifier.matchParentSize())
        if (state.mode.creative) return@Box
        val controls = state.controls
        val canMeter = lens.maxAeRegions > 0 && !controls.manualExposure && !controls.aeLocked
        val canFocus = lens.maxAfRegions > 0 && controls.focusDistance == null && !controls.afLocked
        if (state.phase == CameraPhase.STREAMING && sensor != null) {
            val taps = if (!canMeter && !canFocus) Modifier else Modifier.pointerInput(lens.key, rotation, spec) {
                detectTapGestures { tap ->
                    val view = Dimensions(this.size.width, this.size.height)
                    send(CameraIntent.TapToFocus(MeteringPoint(
                        (tap.x / view.width).coerceIn(0f, 1f), (tap.y / view.height).coerceIn(0f, 1f),
                        view, rotation,
                    )))
                }
            }
            Canvas(Modifier.matchParentSize().then(taps)) {
                controls.meteringPoint?.takeIf { it.displayRotation == rotation }?.let { point ->
                    val c = Offset(point.x * this.size.width, point.y * this.size.height)
                    val s = 22.dp.toPx()
                    val t = 7.dp.toPx()
                    // Precision rangefinder focus bracket (instead of generic circle)
                    val ink = Bench.Brass
                    drawLine(ink, Offset(c.x - s, c.y - s), Offset(c.x - s + t, c.y - s), 1.4.dp.toPx())
                    drawLine(ink, Offset(c.x - s, c.y - s), Offset(c.x - s, c.y - s + t), 1.4.dp.toPx())
                    drawLine(ink, Offset(c.x + s, c.y - s), Offset(c.x + s - t, c.y - s), 1.4.dp.toPx())
                    drawLine(ink, Offset(c.x + s, c.y - s), Offset(c.x + s, c.y - s + t), 1.4.dp.toPx())
                    drawLine(ink, Offset(c.x - s, c.y + s), Offset(c.x - s + t, c.y + s), 1.4.dp.toPx())
                    drawLine(ink, Offset(c.x - s, c.y + s), Offset(c.x - s, c.y + s - t), 1.4.dp.toPx())
                    drawLine(ink, Offset(c.x + s, c.y + s), Offset(c.x + s - t, c.y + s), 1.4.dp.toPx())
                    drawLine(ink, Offset(c.x + s, c.y + s), Offset(c.x + s, c.y + s - t), 1.4.dp.toPx())
                }
            }
        }
    }
}

private val surfaceIds = AtomicLong()

private class PreviewSurface(
    context: Context,
    size: Dimensions,
    private val send: (CameraIntent) -> Unit,
) : SurfaceView(context), SurfaceHolder.Callback {
    private var token: Long? = null

    init {
        holder.setFixedSize(size.width, size.height)
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        token = surfaceIds.incrementAndGet()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        val id = token ?: return
        if (holder.surface.isValid && width > 0 && height > 0) {
            send(CameraIntent.AttachPreview(holder.surface, Dimensions(width, height), id))
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        token?.let { send(CameraIntent.DetachPreview(it)) }
        token = null
    }

    fun dispose() {
        holder.removeCallback(this)
        surfaceDestroyed(holder)
    }
}
