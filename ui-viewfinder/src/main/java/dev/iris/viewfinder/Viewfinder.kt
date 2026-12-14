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
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.font.FontFamily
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
import dev.iris.camera.MeteringPoint
import dev.iris.camera.PreviewSpec
import dev.iris.camera.RecordingPhase
import java.util.concurrent.atomic.AtomicLong

@Composable
fun Viewfinder(state: CameraState, onIntent: (CameraIntent) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        val landscape = maxWidth > maxHeight && maxWidth >= 540.dp
        val panel = if (landscape) (maxWidth * 0.45f).coerceAtMost(360.dp) else 0.dp
        val lens = state.activeLens
        val video = state.mode == CameraMode.VIDEO
        val status = if (state.mode.creative) listOfNotNull(state.creative.error, state.message,
            state.creative.lastSavedPath?.takeIf { !state.creative.busy && state.creative.error == null }
                ?.let { "Saved $it" }).joinToString("\n")
        else if (video) listOfNotNull(state.lookError, state.video.error, state.message, state.video.readout(),
            state.telemetry?.readout(lens, compact = true)).joinToString("\n")
        else listOfNotNull(state.lookError, state.capture.error, state.telemetry?.readout(lens), state.message,
            state.capture.savedReadout()).joinToString("\n")
        Box(Modifier.fillMaxSize().padding(end = panel), contentAlignment = Alignment.Center) {
            state.preview?.let { Preview(it, state, onIntent) }
        }
        Column(Modifier.fillMaxSize().padding(end = panel), horizontalAlignment = Alignment.CenterHorizontally) {
            if (lens != null) {
                MonitoringToolbar(state.monitoring, state.gpuAvailable, state.deviceLevel != null, onIntent)
                if (state.gpuAvailable && !state.mode.creative) LookPills(state, onIntent)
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
                        style = TextStyle(color = Color.White, fontSize = 12.sp,
                            lineHeight = 16.sp, fontFamily = FontFamily.Monospace)
                    )
                }
                val exposure = state.longExposureProgress
                if (exposure.active) {
                    BasicText(exposure.targetDurationNs.exposingLabel(),
                        Modifier.align(Alignment.BottomCenter).background(Color.Black, RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        style = TextStyle(color = Accent, fontSize = 14.sp, fontFamily = FontFamily.Monospace))
                }
            }
            if (video) AudioMeter(state.video.levels)
            val lenses = remember(state.map, state.mode, state.gpuAvailable) {
                state.map.lenses.filter { it.supportsMode(state.mode, state.gpuAvailable) }
            }
            LensSelector(lenses, state.selectedKey, Modifier,
                enabled = !state.creative.busy && !state.capture.inFlight && !state.capture.bursting &&
                    state.video.phase == RecordingPhase.IDLE) {
                onIntent(CameraIntent.SwitchLens(it))
            }
            if (!landscape) Controls(state, onIntent)
        }
        if (landscape) {
            Column(Modifier.width(panel).align(Alignment.CenterEnd)) {
                Controls(state, onIntent)
            }
        }
    }
}

@Composable
private fun Controls(state: CameraState, onIntent: (CameraIntent) -> Unit) {
    val lens = state.activeLens ?: return
    val streaming = state.phase == CameraPhase.STREAMING
    val video = state.mode == CameraMode.VIDEO
    Column(Modifier.fillMaxWidth().background(Color.Black).pointerInput(Unit) { detectTapGestures { } },
        horizontalAlignment = Alignment.CenterHorizontally) {
        // Keep Stop and the clock in reach with an expanded dial on a short landscape display.
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (streaming && !state.mode.creative) ManualStrip(lens, state.controls, state.telemetry?.capture, onIntent)
            val modes = CameraMode.entries.filter { it == state.mode || lens.supportsMode(it, state.gpuAvailable) }
            if (modes.size > 1) {
                ModeSwitcher(state.mode, modes, !state.creative.busy && !state.capture.inFlight && !state.capture.bursting &&
                    state.video.phase == RecordingPhase.IDLE, onIntent)
            }
            if (streaming && state.mode == CameraMode.PHOTO) {
                val supportsAeb = if (state.controls.manualExposure) lens.supportsManualExposure else lens.supportsEv
                CaptureBar(lens, state.capture, supportsAeb, onIntent)
            }
        }
        if (state.mode.creative) CreativeControls(state, onIntent)
        if (video) RecordBar(lens.video, state.video, streaming && state.message == null, onIntent)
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

@Composable
private fun CaptureBar(lens: LensCapabilities, status: CaptureStatus, supportsAeb: Boolean, send: (CameraIntent) -> Unit) {
    val modes = CaptureMode.entries.filter { mode ->
        mode in status.availableModes && when (mode) {
            CaptureMode.RAW_DNG, CaptureMode.RAW_BURST -> lens.rawSensorSupported
            CaptureMode.CLEAN_JPEG -> lens.jpegSupported
        }
    }
    if (modes.isEmpty()) return
    val busy = status.bursting || status.inFlight
    val burstMode = status.mode == CaptureMode.RAW_BURST
    val caption = when {
        status.bursting -> "${status.burstFrameCount} saved\nTap to stop"
        burstMode && status.inFlight -> "${status.burstFrameCount} saved\nFinishing…"
        status.inFlight -> "Capturing…"
        burstMode && status.burstFrameCount > 0 -> "${status.burstFrameCount} saved"
        burstMode -> "Tap to start"
        else -> ""
    }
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
    val enabled = status.bursting || (!busy && status.mode in modes)
    val style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Column(Modifier.fillMaxWidth().background(Color.Black).pointerInput(Unit) { detectTapGestures { } },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup()) {
            for (mode in modes) {
                val selected = mode == status.mode
                Box(Modifier.selectable(selected, enabled = !busy, role = Role.RadioButton) {
                    send(CameraIntent.SetCaptureMode(mode))
                }.sizeIn(minWidth = 64.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
                    BasicText(mode.label, style = style.copy(color = if (selected) Accent else Color.LightGray))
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
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f))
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
            BasicText(caption, Modifier.weight(1f).padding(horizontal = 4.dp),
                style = style.copy(color = if (busy) Accent else Color.White, textAlign = TextAlign.Center))
        }
    }
}

private fun <T> List<T>.nextAfter(value: T) = this[(indexOf(value) + 1) % size]

@Composable
private fun BurstPill(label: String, active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val color = if (active) Accent else Color.LightGray
    Box(Modifier.clip(shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .sizeIn(minWidth = 96.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
        BasicText(label, Modifier.background(Color.Black, shape).border(1.dp, color, shape)
            .padding(horizontal = 16.dp, vertical = 7.dp),
            style = TextStyle(color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium))
    }
}

private fun CameraTelemetry.readout(lens: LensCapabilities?, compact: Boolean = false): String {
    val focal = focalLengthMm?.let { "${it.short()} mm" } ?: "—"
    val zoom = zoomRatio?.let { "${it.short()}×" } ?: "—"
    val array = activeArray?.let { "${it.width}×${it.height}" } ?: "—"
    val output = outputPhysicalId?.takeIf { it != activePhysicalId }?.let { "Output $it  ·  " }.orEmpty()
    if (compact) return "Camera $openedId  ·  Physical ${activePhysicalId ?: "—"}  ·  $focal\n" +
        output + capture.readout(lens?.aeCompensationStep, compact = true)
    return "Camera $openedId  ·  Physical ${activePhysicalId ?: "—"}\n" + output +
        "$focal  ·  Zoom $zoom  ·  Sensor $array\n" + capture.readout(lens?.aeCompensationStep)
}

private fun Float.short() = toString().removeSuffix(".0")

private fun LensCapabilities.label(): String {
    val focal = focalLengthsMm.joinToString("/") { it.short() }
    val side = when (facing) {
        Facing.BACK -> if (focal.isBlank()) "Rear" else ""
        Facing.FRONT -> "Front"
        Facing.EXTERNAL -> "External"
        Facing.UNKNOWN -> "Camera"
    }
    return if (focal.isBlank()) side else "$side $focal mm".trim()
}

@Composable
private fun LensSelector(
    lenses: List<LensCapabilities>,
    selectedKey: String?,
    modifier: Modifier,
    enabled: Boolean,
    choose: (String) -> Unit
) {
    val labels = remember(lenses) {
        val available = lenses.filter { it.routes.isNotEmpty() }
        val counts = available.groupingBy { it.label() }.eachCount()
        available.associate { lens ->
            val label = lens.label()
            lens.key to if (counts[label] == 1) label else "$label · ${lens.key}"
        }
    }
    Row(
        modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        labels.forEach { (lensKey, label) ->
            val active = lensKey == selectedKey
            val shape = RoundedCornerShape(50)
            Box(
                Modifier.clip(shape)
                    .selectable(active, enabled = enabled, role = Role.RadioButton) { choose(lensKey) }
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    label,
                    Modifier.background(if (active) Color.White else Color(0xDB212121), shape)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    style = TextStyle(color = if (active) Color.Black else Color.White,
                        fontSize = 14.sp, fontWeight = FontWeight.Medium)
                )
            }
        }
    }
}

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
        MonitoringOverlays(state.monitoring, state.deviceLevel, Modifier.matchParentSize())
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
