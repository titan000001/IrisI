package dev.iris.viewfinder

import android.content.Context
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.TextStyle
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
import java.util.concurrent.atomic.AtomicLong

@Composable
fun Viewfinder(state: CameraState, onIntent: (CameraIntent) -> Unit, mediaLoader: MediaPreviewLoader? = null) {
    androidx.compose.runtime.CompositionLocalProvider(DialFeedback provides state.preferences.haptics) {
        ControlOrientation(state.uiRotationDegrees) { CameraLayout(state, onIntent, mediaLoader) }
    }
}

@Composable
private fun CameraLayout(state: CameraState, onIntent: (CameraIntent) -> Unit, mediaLoader: MediaPreviewLoader?) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        val landscape = maxWidth > maxHeight && maxWidth >= 540.dp
        val panel = if (landscape) (maxWidth * 0.45f).coerceAtMost(360.dp) else 0.dp
        val lens = state.activeLens
        val video = state.mode == CameraMode.VIDEO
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
        Box(Modifier.fillMaxSize().padding(end = panel), contentAlignment = Alignment.Center) {
            state.preview?.let { Preview(it, state, onIntent) }
        }
        Column(Modifier.fillMaxSize().padding(end = panel), horizontalAlignment = Alignment.CenterHorizontally) {
            if (lens != null) {
                StatusBar(state, onIntent)
                MonitoringToolbar(state.monitoring, state.gpuAvailable, state.deviceLevel != null, onIntent)
                if ((video || state.gpuAvailable) && !state.mode.creative) LookPills(state, onIntent)
            }
            if (video && lens != null) VideoPills(lens.video, state.video, onIntent)
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                val histogram = state.histogram?.takeIf { state.monitoring.showHistogram && state.gpuAvailable }
                if (histogram != null) LiveHistogram(histogram, Modifier.align(Alignment.TopEnd))
                if (status.isNotBlank()) {
                    BasicText(
                        status,
                        Modifier.padding(end = if (histogram != null) 138.dp else 0.dp)
                            .verticalScroll(rememberScrollState())
                            .background(Color(0xB8000000), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        style = Mono.copy(color = if (errors.isEmpty()) Color.White else Alert)
                    )
                }
                val countdown = state.countdownSec
                if (countdown != null && countdown > 0) {
                    BasicText(
                        countdown.toString(),
                        Modifier.align(Alignment.Center)
                            .background(Color(0xA6000000), CircleShape)
                            .padding(horizontal = 28.dp, vertical = 14.dp),
                        style = TextStyle(color = Accent, fontSize = 56.sp, fontWeight = FontWeight.Bold),
                    )
                }
                val exposure = state.longExposureProgress
                if (exposure.active) {
                    BasicText(exposure.targetDurationNs.exposingLabel(),
                        Modifier.align(Alignment.BottomCenter).background(Color.Black, RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        style = Mono.copy(color = Accent, fontSize = 14.sp))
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
    Column(Modifier.fillMaxWidth().background(Color.Black).pointerInput(Unit) { detectTapGestures { } },
        horizontalAlignment = Alignment.CenterHorizontally) {
        // Keep Stop and the clock in reach with an expanded dial on a short landscape display.
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally) {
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
    val style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Column(Modifier.fillMaxWidth().background(Color.Black).pointerInput(Unit) { detectTapGestures { } },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup()) {
            for (mode in modes) {
                val selected = mode == status.mode
                Box(Modifier.selectable(selected, enabled = !busy, role = Role.RadioButton) {
                    send(CameraIntent.SetCaptureMode(mode))
                }.sizeIn(minWidth = 64.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
                    BasicText(mode.label, Modifier.oriented(), style = style.copy(color = if (selected) Accent else Color.LightGray))
                }
            }
        }
        if (burstMode && status.mode in modes) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val limit = status.burstLimit
                BurstPill("Limit: ${limit ?: "∞"}", limit != null, !busy) {
                    send(CameraIntent.SetBurstLimit(BurstOptions.limits.nextAfter(limit)))
                }
                if (supportsAeb) {
                    val step = status.burstBracketEvStep
                    val value = if (step == 0f) "OFF" else "±${step.short()} EV"
                    BurstPill("AEB: $value", step != 0f, !busy) {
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
    Box(Modifier.size(72.dp).clip(CircleShape).background(Color.Black)
        .semantics { contentDescription = description }
        .clickable(enabled = enabled, role = Role.Button) { send(action) },
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val ring = if (busy) Accent else Color.White
            drawCircle(ring, center.x - 2.dp.toPx(), style = Stroke(3.dp.toPx()))
            if (!status.bursting) drawCircle(ring, center.x - 8.dp.toPx(), style = Stroke(1.dp.toPx()))
        }
        if (status.bursting) Box(Modifier.size(24.dp).background(Accent, RoundedCornerShape(4.dp)))
    }
}

@Composable
private fun ShutterRow(
    state: CameraState, send: (CameraIntent) -> Unit, mediaLoader: MediaPreviewLoader?, shutter: @Composable () -> Unit,
) {
    val still = state.capture
    val busy = state.busy
    var presetsOpen by remember(state.mode, busy) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).sizeIn(minHeight = 72.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val item = state.latestMedia
            if (!busy && item != null && mediaLoader != null) ReviewButton(item, mediaLoader, state.galleryError, send)
            else if (still.bursting || (still.inFlight && still.mode == CaptureMode.RAW_BURST)) {
                BasicText("${still.burstFrameCount} saved", Modifier.oriented(), style = Mono.copy(color = Accent))
            }
        }
        shutter()
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            when {
                busy && state.mode == CameraMode.VIDEO -> RecordingClock(state.video)
                busy -> {
                    val caption = when {
                        still.bursting -> "Tap to stop"
                        still.mode == CaptureMode.RAW_BURST -> "Finishing…"
                        else -> "Capturing…"
                    }
                    BasicText(caption, Modifier.oriented(), style = Mono.copy(color = Accent, textAlign = TextAlign.Center))
                }
                else -> Pill("PRESET", "PRESET", !state.presetBusy && state.phase == CameraPhase.STREAMING) {
                    presetsOpen = true
                }
            }
        }
    }
    if (presetsOpen) PresetSheet(state, send) { presetsOpen = false }
}

private fun <T> List<T>.nextAfter(value: T) = this[(indexOf(value) + 1) % size]

@Composable
private fun BurstPill(label: String, active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val color = if (active) Accent else Color.LightGray
    Box(Modifier.clip(shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .sizeIn(minWidth = 96.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
        BasicText(label, Modifier.oriented().background(Color.Black, shape).border(1.dp, color, shape)
            .padding(horizontal = 16.dp, vertical = 7.dp),
            style = Mono.copy(color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium))
    }
}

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
    // Fit the rotated output, even on a fallback holder with a different aspect.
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
                onRelease = { it.dispose() }
            )
        }
        val lens = state.activeLens ?: return@Box
        MonitoringOverlays(state.monitoring, state.deviceLevel, state.uiRotationDegrees, Modifier.matchParentSize())
        if (state.mode.creative) return@Box
        val controls = state.controls
        val canMeter = lens.maxAeRegions > 0 && !controls.manualExposure && !controls.aeLocked
        val canFocus = lens.maxAfRegions > 0 && controls.focusDistance == null && !controls.afLocked
        if (state.phase == CameraPhase.STREAMING && sensor != null) {
            // The overlay has exactly the SurfaceView bounds. Letterbox bars cannot generate taps.
            val taps = if (!canMeter && !canFocus) Modifier else Modifier.pointerInput(lens.key, rotation, spec) {
                detectTapGestures { tap ->
                    val view = Dimensions(this.size.width, this.size.height)
                    send(CameraIntent.TapToFocus(MeteringPoint(
                        (tap.x / view.width).coerceIn(0f, 1f), (tap.y / view.height).coerceIn(0f, 1f),
                        view, rotation
                    )))
                }
            }
            Canvas(Modifier.matchParentSize().then(taps)) {
                controls.meteringPoint?.takeIf { it.displayRotation == rotation }?.let { point ->
                    val center = Offset(point.x * this.size.width, point.y * this.size.height)
                    drawCircle(Color.Black.copy(alpha = 0.55f), 22.dp.toPx(), center, style = Stroke(3.dp.toPx()))
                    drawCircle(Accent, 22.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
                }
            }
        }
    }
}

private val surfaceIds = AtomicLong()

private class PreviewSurface(
    context: Context,
    size: Dimensions,
    private val send: (CameraIntent) -> Unit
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
