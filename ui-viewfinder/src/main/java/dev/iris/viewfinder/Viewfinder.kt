package dev.iris.viewfinder

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
import dev.iris.camera.ColorProfile
import dev.iris.camera.Facing
import dev.iris.camera.LensCapabilities
import dev.iris.camera.MediaPreviewLoader
import dev.iris.camera.MeteringPoint
import dev.iris.camera.PreviewSpec
import dev.iris.camera.RecordingPhase
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun CameraAccessRequired(settingsOnly: Boolean, onRequest: () -> Unit) {
    IrisTheme {
        Column(
            Modifier.fillMaxSize().background(IrisPalette.Void).safeDrawingPadding()
                .verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text("Camera access required", style = MaterialTheme.typography.titleLarge, color = IrisPalette.Ink)
            Text(
                if (settingsOnly) "Open Permissions and allow Camera to use the viewfinder."
                else "Allow camera access to preview the scene and capture photos and video.",
                color = IrisPalette.InkSecondary, textAlign = TextAlign.Center,
            )
            IrisActionButton(if (settingsOnly) "Open app settings" else "Allow camera", onClick = onRequest)
        }
    }
}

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
    BoxWithConstraints(Modifier.fillMaxSize().background(IrisPalette.Void).safeDrawingPadding()) {
        val landscape = maxWidth > maxHeight && maxWidth >= 540.dp
        val panel = if (landscape) (maxWidth * 0.45f).coerceAtMost(360.dp) else 0.dp
        val lens = state.activeLens
        val video = state.mode == CameraMode.VIDEO
        var lutPreview by remember(state.selectedKey, state.mode, state.setupAvailable) { mutableStateOf<LutPreviewSession?>(null) }
        val previewingLut = lutPreview != null
        var active by remember(state.selectedKey, state.mode, state.busy, state.countdownSec != null, state.video.phase) {
            mutableStateOf<FinderPanel?>(FinderPanel.Telemetry.takeIf { state.telemetryExpanded && state.setupAvailable })
        }
        // Preset loading can temporarily block setup. Only explicit actions change the HUD state.
        LaunchedEffect(state.telemetryExpanded, state.setupAvailable) {
            if (state.telemetryExpanded && state.setupAvailable && active == null) active = FinderPanel.Telemetry
            if (!state.telemetryExpanded && active == FinderPanel.Telemetry) active = null
        }
        fun show(next: FinderPanel?) {
            active = next
            val expand = next == FinderPanel.Telemetry && state.setupAvailable
            if (state.telemetryExpanded != expand) onIntent(CameraIntent.SetTelemetryExpanded(expand))
        }
        fun select(next: FinderPanel) = show(active.toggle(next))
        fun dismiss() = show(null)
        val dismissCurrent by rememberUpdatedState { dismiss() }
        fun dispatch(intent: CameraIntent) {
            when (intent) {
                is CameraIntent.SwitchLens, is CameraIntent.SetMode, is CameraIntent.ApplyPreset,
                is CameraIntent.SetShowAllPhysicalLenses, CameraIntent.RefreshLatestMedia,
                CameraIntent.StartRecording, CameraIntent.CaptureStill, CameraIntent.StartBurst,
                CameraIntent.StartLightPaint, CameraIntent.StartTimelapse -> dismiss()
                is CameraIntent.SetCaptureMode -> if (intent.mode != CaptureMode.RAW_BURST) dismiss()
                else -> Unit
            }
            onIntent(intent)
        }
        fun compare(holding: Boolean) {
            val current = lutPreview ?: return
            if (current.comparing == holding || current.selectedLut == null) return
            lutPreview = current.copy(comparing = holding)
            if (holding) onIntent(CameraIntent.SelectLut(null)) else current.restoreSelection(onIntent)
        }
        fun cancelPreview() {
            val session = lutPreview ?: return
            lutPreview = null
            session.copy(selectedLut = session.initialLut, selectedBake = session.initialBake).restoreSelection(onIntent)
        }
        BackHandler(enabled = active != null || previewingLut) {
            if (previewingLut) cancelPreview() else dismiss()
        }
        val issue = when (state.mode) {
            CameraMode.PHOTO -> state.capture.error
            CameraMode.VIDEO -> state.video.error
            else -> state.creative.error
        }
        val errors = listOfNotNull(state.message, issue, state.lookError, state.presetError, state.galleryError, state.settingsError)
        val warningClip = state.video.lastSavedPath?.takeIf {
            video && state.video.phase == RecordingPhase.IDLE && state.video.actual?.audioTimingWarning == true
        }
        var showTimingWarning by remember(warningClip) { mutableStateOf(warningClip != null) }
        LaunchedEffect(warningClip) {
            if (warningClip != null) {
                delay(6_000)
                showTimingWarning = false
            }
        }
        val status = buildList {
            addAll(errors)
            if (showTimingWarning && active != FinderPanel.Telemetry) {
                add("Video saved · Check audio sync in playback")
            }
            if (video && state.video.settings?.option?.profile == ColorProfile.LOG && state.video.logAccepted != true &&
                active != FinderPanel.Telemetry && state.phase == CameraPhase.STREAMING) {
                add(if (state.video.logAccepted == false) "S-Log3 unavailable · choose another profile" else "Waiting for S-Log3 preview")
            }
            if (active == FinderPanel.Telemetry) {
                state.telemetry?.readout(lens)?.let { add(it) }
                if (video) state.video.readout()?.let { add(it) }
                if (state.mode.creative) state.creative.lastSavedPath?.let { add("Saved ${it.substringAfterLast('/')}") }
                if (state.mode == CameraMode.PHOTO) state.capture.savedReadout()?.let { add(it) }
            }
        }.joinToString("\n")
        Box(Modifier.fillMaxSize().padding(end = if (previewingLut) 0.dp else panel), contentAlignment = Alignment.Center) {
            state.preview?.let { Preview(it, state, onIntent) }
            if (active != null) {
                // Consume the dismissal tap even on a lens without metering regions.
                Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismissCurrent() } })
            }
            val activeSession = lutPreview
            if (activeSession != null) {
                Box(Modifier.matchParentSize().pointerInput(activeSession.selectedLut) {
                    awaitEachGesture {
                        awaitFirstDown().consume()
                        compare(true)
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            compare(false)
                        }
                    }
                })
            }
        }
        val activeSession = lutPreview
        if (activeSession != null) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                LutPreviewTopBar(
                    session = activeSession,
                    onCancel = ::cancelPreview,
                    onApply = {
                        compare(false)
                        lutPreview = null
                    },
                )
                LutPreviewBottomBar(
                    state = state,
                    session = activeSession,
                    onSelect = { lut ->
                        val bake = if (lut == activeSession.selectedLut) activeSession.selectedBake else state.preferences.bake
                        val next = activeSession.copy(selectedLut = lut, selectedBake = lut != null && bake, comparing = false)
                        lutPreview = next
                        next.restoreSelection(onIntent)
                    },
                    onCompareChange = ::compare,
                    onToggleBake = { bake ->
                        lutPreview = activeSession.copy(selectedBake = bake)
                        onIntent(CameraIntent.SetLutBakeIn(bake))
                    },
                    onImportSingle = {
                        cancelPreview()
                        onIntent(CameraIntent.PickLut)
                    },
                    onImportBatch = {
                        cancelPreview()
                        onIntent(CameraIntent.PickLuts)
                    },
                )
            }
            return@BoxWithConstraints
        }
        Column(Modifier.fillMaxSize().padding(end = panel), horizontalAlignment = Alignment.CenterHorizontally) {
            if (lens != null) {
                StatusBar(state, active == FinderPanel.Telemetry, { select(FinderPanel.Telemetry) }, ::dismiss, ::dispatch)
                if (state.liveAdjustments || state.creative.busy) {
                    ViewfinderTools(state, active, ::select, ::dispatch) {
                        dismiss()
                        lutPreview = LutPreviewSession(state.activeLut, state.lutBakeIn, state.activeLut)
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                val histogram = state.histogram?.takeIf {
                    state.monitoring.showHistogram && state.gpuAvailable && status.isEmpty() && state.countdownSec == null
                }
                if (histogram != null) LiveHistogram(histogram, Modifier.align(Alignment.TopEnd))
                if (status.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .heightIn(max = 174.dp)
                            .embossedSurface(
                                fill = if (errors.isEmpty()) IrisPalette.GlassFill else Color(0xE026121A),
                                borderColor = if (errors.isEmpty()) IrisPalette.BorderStrong else IrisPalette.Coral,
                                glowAccent = if (errors.isEmpty()) null else IrisPalette.Coral,
                                cornerRadius = 16.dp,
                            )
                            .clip(HudSquircle)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = if (errors.isEmpty()) IrisPalette.Ink else IrisPalette.Coral,
                            ),
                        )
                    }
                }
                val countdown = state.countdownSec
                if (countdown != null && countdown > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(96.dp)
                            .luminousGlow(IrisPalette.Amber, enabled = true, radius = 16.dp, alpha = 0.55f, isCircle = true)
                            .embossedSurface(
                                fill = IrisPalette.GlassFill,
                                borderColor = IrisPalette.Amber,
                                glowAccent = IrisPalette.Amber,
                                cornerRadius = 48.dp,
                                borderWidth = 1.5.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            countdown.toString(),
                            modifier = Modifier.orientedIcon(),
                            style = MaterialTheme.typography.displaySmall.copy(color = IrisPalette.Amber),
                        )
                    }
                }
                val exposure = state.longExposureProgress
                if (exposure.active) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .luminousGlow(IrisPalette.Cyan, enabled = true, radius = 12.dp, cornerRadius = 50.dp, alpha = 0.5f)
                            .embossedSurface(
                                fill = IrisPalette.GlassFill,
                                borderColor = IrisPalette.Cyan,
                                glowAccent = IrisPalette.Cyan,
                                cornerRadius = 50.dp,
                            )
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            exposure.targetDurationNs.exposingLabel(),
                            style = MaterialTheme.typography.labelLarge.copy(color = IrisPalette.Cyan),
                        )
                    }
                }
            }
            Box {
                if (video) AudioMeter(state.video.levels)
            }
            if (state.liveAdjustments) LensSelector(state, active == FinderPanel.Lenses, { select(FinderPanel.Lenses) }, ::dispatch)
            if (!landscape) Controls(state, ::dispatch, mediaLoader, active, ::select, ::dismiss)
        }
        if (landscape) {
            Column(Modifier.width(panel).align(Alignment.CenterEnd)) {
                Controls(state, ::dispatch, mediaLoader, active, ::select, ::dismiss)
            }
        }
    }
}

@Composable
private fun Controls(
    state: CameraState,
    onIntent: (CameraIntent) -> Unit,
    mediaLoader: MediaPreviewLoader?,
    active: FinderPanel?,
    select: (FinderPanel) -> Unit,
    dismiss: () -> Unit,
) {
    val lens = state.activeLens ?: return
    val streaming = state.phase == CameraPhase.STREAMING
    val captures = supportedCaptureModes(lens, state.capture)
    val manualActive = state.controls.manualExposure || state.controls.focusDistance != null || state.controls.whiteBalance != null
    Column(
        Modifier
            .fillMaxWidth()
            .background(IrisPalette.Surface.copy(alpha = 0.96f), RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (streaming && !state.mode.creative && state.liveAdjustments) {
                ManualStrip(
                    lens = lens,
                    selected = active as? FinderPanel.Manual,
                    select = select,
                    controls = state.controls,
                    capture = state.telemetry?.capture,
                    gpuAvailable = state.gpuAvailable,
                    peakingActive = state.monitoring.showFocusPeaking,
                    send = onIntent,
                )
            }
            val modes = CameraMode.entries.filter { it == state.mode || lens.supportsMode(it, state.gpuAvailable) }
            if (modes.size > 1 && state.setupAvailable && active !is FinderPanel.Manual) {
                ModeSwitcher(state.mode, modes, onIntent)
            }
        }
        if (state.mode.creative && state.creative.busy) {
            CreativeProgress(state, onIntent)
        } else {
            ShutterRow(state, onIntent, mediaLoader, dismiss) {
                val ready = streaming && state.message == null && !state.presetBusy
                when (state.mode) {
                    CameraMode.PHOTO -> when {
                        state.countdownSec != null -> IrisActionButton("Cancel", icon = IrisIcons.Close, primary = false,
                            description = "Cancel self-timer") {
                            onIntent(CameraIntent.CancelSelfTimer)
                        }
                        captures.isNotEmpty() -> PhotoShutter(state.capture, captures, ready, manualActive, onIntent)
                        streaming -> Text("Preview only", style = MaterialTheme.typography.labelMedium.copy(color = IrisPalette.InkMuted))
                    }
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

internal fun supportedCaptureModes(lens: LensCapabilities, status: CaptureStatus) =
    CaptureMode.entries.filter { mode ->
        mode in status.availableModes && when (mode) {
            CaptureMode.RAW_DNG, CaptureMode.RAW_BURST -> lens.rawSensorSupported
            CaptureMode.CLEAN_JPEG -> lens.jpegSupported
        }
    }

@Composable
internal fun CaptureOptions(modes: List<CaptureMode>, status: CaptureStatus, supportsAeb: Boolean, send: (CameraIntent) -> Unit) {
    if (modes.isEmpty()) return
    val busy = status.bursting || status.inFlight
    val burstMode = status.mode == CaptureMode.RAW_BURST
    Column(
        Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }.padding(top = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            IrisSegmentedTrack {
                for (mode in modes) {
                    val accent = when (mode) {
                        CaptureMode.RAW_DNG -> IrisPalette.Amber
                        CaptureMode.RAW_BURST -> IrisPalette.Coral
                        CaptureMode.CLEAN_JPEG -> IrisPalette.Cyan
                    }
                    IrisSegmentItem(
                        label = mode.label,
                        selected = mode == status.mode,
                        enabled = !busy,
                        compact = true,
                        minWidthDp = 58,
                        accent = accent,
                    ) { send(CameraIntent.SetCaptureMode(mode)) }
                }
            }
        }
        if (burstMode && status.mode in modes) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val limit = status.burstLimit
                IrisPillButton("Limit: ${limit ?: "∞"}", "LIM ${limit ?: "∞"}", !busy, highlight = limit != null, accent = IrisPalette.Amber) {
                    send(CameraIntent.SetBurstLimit(BurstOptions.limits.nextAfter(limit)))
                }
                if (supportsAeb) {
                    val step = status.burstBracketEvStep
                    val value = if (step == 0f) "OFF" else "±${step.short()}"
                    IrisPillButton("AEB: $value", "AEB $value", !busy, highlight = step != 0f, accent = IrisPalette.Amber) {
                        send(CameraIntent.SetBurstBracketEvStep(BurstOptions.evSteps.nextAfter(step)))
                    }
                }
            }
        }
    }
}

/**
 * Multi-layered concentric Photo Shutter with soft luminous pad (#30E3CA cyan in manual/Pro,
 * #FFFFFF crisp white in Auto, #FF4081 coral pulsing square in burst), embossed outer ring & micro-ticks.
 */
@Composable
private fun PhotoShutter(
    status: CaptureStatus,
    modes: List<CaptureMode>,
    ready: Boolean,
    manualActive: Boolean,
    send: (CameraIntent) -> Unit,
) {
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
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
        targetValue = if (status.bursting) 26.dp else 54.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "shutterSize",
    )
    val innerRadius by animateDpAsState(
        targetValue = if (status.bursting) 8.dp else 27.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "shutterRadius",
    )
    val accent = when {
        status.bursting -> IrisPalette.Coral
        busy -> IrisPalette.Amber
        manualActive || burstMode -> IrisPalette.Cyan
        else -> IrisPalette.PureWhite
    }
    val ringColor by animateColorAsState(
        when {
            !enabled -> IrisPalette.InkDim
            else -> accent.copy(alpha = 0.85f)
        },
        label = "shutterRing",
    )

    Box(
        modifier = Modifier
            .size(80.dp)
            .pressScale(interaction)
            .semantics { contentDescription = description }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button) {
                haptics.bump(hapticsOn)
                send(action)
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(80.dp)) {
            val outerR = size.minDimension / 2f - 4.dp.toPx()
            if (enabled) {
                drawIntoCanvas { canvas ->
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = accent.copy(alpha = 0.34f).toArgb()
                        style = Paint.Style.STROKE
                        strokeWidth = 4.dp.toPx()
                        maskFilter = BlurMaskFilter(9.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
                    }
                    canvas.nativeCanvas.drawCircle(center.x, center.y, outerR, paint)
                }
            }
            // Embossed outer ring
            drawCircle(
                color = ringColor,
                radius = outerR,
                style = Stroke(width = 2.4.dp.toPx()),
            )
            // Tactile knurled micro-ticks along outer bezel
            for (i in 0 until 24) {
                val rad = (i * 15.0) * PI / 180.0
                val inner = Offset(center.x + (outerR - 3.5.dp.toPx()) * cos(rad).toFloat(), center.y + (outerR - 3.5.dp.toPx()) * sin(rad).toFloat())
                val outer = Offset(center.x + (outerR - 1.dp.toPx()) * cos(rad).toFloat(), center.y + (outerR - 1.dp.toPx()) * sin(rad).toFloat())
                drawLine(IrisPalette.InkSecondary.copy(alpha = if (enabled) 0.28f else 0.12f), inner, outer, 1.dp.toPx(), StrokeCap.Round)
            }
        }
        // Soft luminous inner pad
        Box(
            Modifier
                .size(innerSize)
                .luminousGlow(accent, enabled = enabled, radius = 11.dp, cornerRadius = innerRadius, alpha = 0.58f)
                .background(
                    brush = if (enabled) {
                        Brush.radialGradient(
                            colors = listOf(Color.White, accent.copy(alpha = 0.92f)),
                        )
                    } else {
                        Brush.verticalGradient(listOf(IrisPalette.Raised, IrisPalette.Recessed))
                    },
                    shape = RoundedCornerShape(innerRadius),
                ),
        )
    }
}

@Composable
private fun ShutterRow(
    state: CameraState,
    send: (CameraIntent) -> Unit,
    mediaLoader: MediaPreviewLoader?,
    dismiss: () -> Unit,
    shutter: @Composable () -> Unit,
) {
    val still = state.capture
    val busy = state.busy
    var presetsOpen by remember(state.mode, busy, state.countdownSec != null) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp).sizeIn(minHeight = 82.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val item = state.latestMedia
            if (state.setupAvailable && item != null && mediaLoader != null) ReviewButton(item, mediaLoader, state.galleryError, send)
            else if (still.bursting || (still.inFlight && still.mode == CaptureMode.RAW_BURST)) {
                Text("${still.burstFrameCount} SAVED",
                    style = MaterialTheme.typography.labelLarge.copy(color = IrisPalette.Amber))
            }
        }
        shutter()
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            when {
                state.countdownSec != null -> Unit
                busy && state.mode == CameraMode.VIDEO -> RecordingClock(state.video)
                busy -> {
                    val caption = when {
                        still.bursting -> "STOP"
                        still.mode == CaptureMode.RAW_BURST -> "FINISHING"
                        else -> "CAPTURING"
                    }
                    Text(caption,
                        style = MaterialTheme.typography.labelSmall.copy(color = IrisPalette.Amber, textAlign = TextAlign.Center))
                }
                else -> SquircleHudButton(
                    icon = IrisIcons.Presets,
                    description = "PRESET",
                    active = false,
                    enabled = !state.presetBusy && state.phase == CameraPhase.STREAMING,
                    accent = IrisPalette.Violet,
                    size = 48.dp,
                ) {
                    dismiss()
                    presetsOpen = true
                }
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
        // Keep the host attached across output changes. SessionEngine waits for the
        // actual buffer dimensions reported by surfaceChanged before opening the camera.
        AndroidView(
            factory = { context -> PreviewSurface(context) { send(it) } },
            modifier = Modifier.matchParentSize(),
            onReset = null,
            onRelease = { it.dispose() },
            update = { it.resize(size) },
        )
        val lens = state.activeLens ?: return@Box
        MonitoringOverlays(state.monitoring, state.deviceLevel, state.uiRotationDegrees, Modifier.matchParentSize())
        if (state.mode.creative || !state.liveAdjustments) return@Box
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
                    val s = 26.dp.toPx()
                    val r = 10.dp.toPx()
                    val ink = IrisPalette.Amber
                    // Glowing organic corner brackets matching Tactile Material You reticle
                    drawIntoCanvas { canvas ->
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = ink.copy(alpha = 0.55f).toArgb()
                            style = Paint.Style.STROKE
                            strokeWidth = 3.dp.toPx()
                            strokeCap = Paint.Cap.ROUND
                            maskFilter = BlurMaskFilter(6.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
                        }
                        canvas.nativeCanvas.drawRoundRect(c.x - s, c.y - s, c.x + s, c.y + s, r, r, p)
                    }
                    val arcSz = Size(r * 2f, r * 2f)
                    val sw = 2.dp.toPx()
                    drawArc(ink, 180f, 90f, false, Offset(c.x - s, c.y - s), arcSz, style = Stroke(sw, cap = StrokeCap.Round))
                    drawArc(ink, 270f, 90f, false, Offset(c.x + s - 2 * r, c.y - s), arcSz, style = Stroke(sw, cap = StrokeCap.Round))
                    drawArc(ink, 0f, 90f, false, Offset(c.x + s - 2 * r, c.y + s - 2 * r), arcSz, style = Stroke(sw, cap = StrokeCap.Round))
                    drawArc(ink, 90f, 90f, false, Offset(c.x - s, c.y + s - 2 * r), arcSz, style = Stroke(sw, cap = StrokeCap.Round))
                    drawCircle(ink.copy(alpha = 0.85f), 2.5.dp.toPx(), c)
                }
            }
        }
    }
}

private val surfaceIds = AtomicLong()

private class PreviewSurface(
    context: Context,
    private val send: (CameraIntent) -> Unit,
) : SurfaceView(context), SurfaceHolder.Callback {
    private var token: Long? = null

    private var requestedSize: Dimensions? = null

    init {
        holder.addCallback(this)
    }

    fun resize(size: Dimensions) {
        if (requestedSize == size) return
        requestedSize = size
        holder.setFixedSize(size.width, size.height)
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
