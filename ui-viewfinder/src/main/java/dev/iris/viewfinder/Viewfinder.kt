package dev.iris.viewfinder

import android.content.Context
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.foundation.layout.*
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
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
import dev.iris.camera.CaptureMode
import dev.iris.camera.CaptureStatus
import dev.iris.camera.ColorProfile
import dev.iris.camera.Dimensions
import dev.iris.camera.Facing
import dev.iris.camera.LensCapabilities
import dev.iris.camera.MediaPreviewLoader
import dev.iris.camera.MeteringPoint
import dev.iris.camera.PhotoPreviewSource
import dev.iris.camera.PreviewSpec
import dev.iris.camera.RecordingPhase
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay

@Composable
fun CameraAccessRequired(settingsOnly: Boolean, onRequest: () -> Unit) {
    IrisTheme {
        Column(
            Modifier.fillMaxSize().background(BgCanvas).safeDrawingPadding()
                .verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text("Camera access required", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Text(
                if (settingsOnly) "Open Permissions and allow Camera to use the viewfinder."
                else "Allow camera access to preview the scene and capture photos and video.",
                color = TextSecondary, textAlign = TextAlign.Center,
            )
            IrisActionButton(if (settingsOnly) "Open app settings" else "Allow camera", onClick = onRequest)
        }
    }
}

@Composable
fun Viewfinder(state: CameraState, onIntent: (CameraIntent) -> Unit, mediaLoader: MediaPreviewLoader? = null, viewfinderModifier: Modifier = Modifier) {
    // Suppress actuator haptics while recording video so clicks never leak into the microphone.
    val hapticsAllowed = state.preferences.haptics && state.video.phase != RecordingPhase.RECORDING
    IrisTheme {
        CompositionLocalProvider(DialFeedback provides hapticsAllowed) {
            ControlOrientation(state.uiRotationDegrees) { CameraLayout(state, onIntent, mediaLoader, viewfinderModifier) }
        }
    }
}

private enum class Utility { Settings, Review }

@Composable
private fun CameraLayout(state: CameraState, onIntent: (CameraIntent) -> Unit, mediaLoader: MediaPreviewLoader?, viewfinderModifier: Modifier) {
    var page by remember(state.setupAvailable) { mutableStateOf<Utility?>(null) }
    val item = state.latestMedia
    var reviewedUri by remember { mutableStateOf<android.net.Uri?>(null) }
    LaunchedEffect(item?.uri, page) { if (page == Utility.Review && item?.uri != reviewedUri) page = null }
    Box(Modifier.fillMaxSize().background(BgCanvas)) {
        BoxWithConstraints(Modifier.fillMaxSize().then(if (page == null) Modifier else Modifier.clearAndSetSemantics { })
            .statusBarsPadding().navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
            val landscape = maxWidth > maxHeight && maxWidth >= 540.dp
            val panel = if (landscape) (maxWidth * 0.45f).coerceAtMost(360.dp) else 0.dp
            // Only HUDs reserve space for the resting controls. Opening a drawer must
            // never resize the surface or move the frame under a metering point.
            val top = 96.dp
            val deck = if (landscape) 0.dp else 224.dp
            val previewStage = Modifier.fillMaxSize().padding(end = panel)
            val overlayStage = previewStage.padding(top = top, bottom = deck)
            val biasPx = with(LocalDensity.current) { (top - deck).roundToPx() }
            val framing = remember(biasPx) { object : Alignment {
                override fun align(size: IntSize, space: IntSize, layoutDirection: LayoutDirection): IntOffset {
                    // Center on the clear area, using only spare space so no edge is cropped.
                    val spare = (space.height - size.height).coerceAtLeast(0)
                    return IntOffset((space.width - size.width) / 2, ((spare + biasPx) / 2).coerceIn(0, spare))
                }
            } }
            val dock = if (landscape) Modifier.width(panel).align(Alignment.BottomEnd)
                else Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(top = top)
            val lens = state.activeLens
            val video = state.mode == CameraMode.VIDEO
            var lutPreview by remember(state.selectedKey, state.mode, state.setupAvailable) { mutableStateOf<LutPreviewSession?>(null) }
            val previewingLut = lutPreview != null
            // Keep the same panel state and its callbacks while the live video stream
            // moves from preview to recording. Finalization still closes the panel.
            val recordingVideo = video && state.video.phase == RecordingPhase.RECORDING
            var active by remember(state.selectedKey, state.mode, state.busy && !recordingVideo, state.countdownSec != null) {
                mutableStateOf<FinderPanel?>(FinderPanel.Telemetry.takeIf { state.telemetryExpanded && state.setupAvailable })
            }
            val latestMonitoring by rememberUpdatedState(state.monitoring)
            var autoPeakingActive by remember { mutableStateOf(false) }
            var autoZebrasActive by remember { mutableStateOf(false) }
            val focusPanelOpen = state.gpuAvailable && state.preferences.autoPeakingOnFocus && active == FinderPanel.Manual.MF
            DisposableEffect(focusPanelOpen) {
                var turnedOn = false
                if (focusPanelOpen && !latestMonitoring.showFocusPeaking) {
                    turnedOn = true
                    autoPeakingActive = true
                    onIntent(CameraIntent.SetFocusPeaking(true))
                }
                onDispose {
                    if (turnedOn && autoPeakingActive) {
                        autoPeakingActive = false
                        onIntent(CameraIntent.SetFocusPeaking(false))
                    }
                }
            }
            val exposurePanelOpen = state.gpuAvailable && state.preferences.autoZebrasOnExposure &&
                active in listOf(FinderPanel.Manual.ISO, FinderPanel.Manual.SS, FinderPanel.Manual.EV)
            DisposableEffect(exposurePanelOpen) {
                var turnedOn = false
                if (exposurePanelOpen && !latestMonitoring.showZebras) {
                    turnedOn = true
                    autoZebrasActive = true
                    onIntent(CameraIntent.SetZebras(true))
                }
                onDispose {
                    if (turnedOn && autoZebrasActive) {
                        autoZebrasActive = false
                        onIntent(CameraIntent.SetZebras(false))
                    }
                }
            }
            // Preset loading can temporarily block setup. Only explicit actions change the HUD state.
            LaunchedEffect(state.telemetryExpanded, state.setupAvailable) {
                if (state.telemetryExpanded && state.setupAvailable && active == null) active = FinderPanel.Telemetry
                if (!state.telemetryExpanded && active == FinderPanel.Telemetry) active = null
            }
            LaunchedEffect(recordingVideo) {
                if (recordingVideo && active !is FinderPanel.Manual && active != FinderPanel.Zoom) active = null
            }
            fun show(next: FinderPanel?) {
                active = next
                val expand = next == FinderPanel.Telemetry && state.setupAvailable
                if (state.telemetryExpanded != expand) onIntent(CameraIntent.SetTelemetryExpanded(expand))
            }
            // A new lens or a finished take replaces the panel state. Pass lambdas so
            // retained controls don't keep an equal local function reference to the old state.
            val select: (FinderPanel) -> Unit = { show(active.toggle(it)) }
            val dismiss = { show(null) }
            val dismissCurrent by rememberUpdatedState(dismiss)
            fun dispatch(intent: CameraIntent) {
                when (intent) {
                    is CameraIntent.SetFocusPeaking -> autoPeakingActive = false
                    is CameraIntent.SetZebras -> autoZebrasActive = false
                    CameraIntent.StartRecording -> if (active !is FinderPanel.Manual && active != FinderPanel.Zoom) dismiss()
                    is CameraIntent.SwitchLens, is CameraIntent.SetMode, is CameraIntent.ApplyPreset,
                    is CameraIntent.SetShowAllPhysicalLenses, CameraIntent.RefreshLatestMedia,
                    CameraIntent.CaptureStill, CameraIntent.StartBurst,
                    CameraIntent.StartLightPaint, CameraIntent.StartTimelapse -> dismiss()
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
                if (recordingVideo && active != FinderPanel.Telemetry) {
                    thermalLabel(state.video.thermalStatus)?.let { add("$it · Device warming up") }
                }
                if (video && state.video.settings?.option?.profile == ColorProfile.LOG && state.video.logAccepted != true &&
                    active != FinderPanel.Telemetry && state.phase == CameraPhase.STREAMING) {
                    add(if (state.video.logAccepted == false) "S-Log3 unavailable · choose another profile" else "Waiting for S-Log3 preview")
                }
            }.joinToString("\n")
            Box(previewStage.testTag("PreviewStage"), contentAlignment = framing) {
                if (active != null) {
                    // The unused margins can close a panel but must never change the crop.
                    Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismissCurrent() } })
                }
                state.preview?.let {
                    val image = if (previewingLut) viewfinderModifier else viewfinderModifier.videoPinch(state, onIntent)
                    Preview(it, state, onIntent, image, dismiss.takeIf { active != null })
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
            if (lens != null) {
                Column(Modifier.fillMaxWidth().padding(end = panel).pointerInput(Unit) { detectTapGestures { } }) {
                    Box(Modifier.heightIn(min = 48.dp)) {
                        StatusBar(state, active == FinderPanel.Telemetry && !previewingLut, {
                            if (previewingLut) cancelPreview()
                            select(FinderPanel.Telemetry)
                        }, { if (previewingLut) cancelPreview(); dismiss() }, { page = Utility.Settings }, ::dispatch)
                    }
                    if (!previewingLut && (state.liveAdjustments || state.creative.busy)) {
                        Box(Modifier.heightIn(min = 48.dp)) {
                            ViewfinderTools(state, active, select, {
                                dismiss()
                                lutPreview = LutPreviewSession(state.activeLut, state.lutBakeIn, state.activeLut)
                            }, ::dispatch)
                        }
                    }
                }
            }
            Box(overlayStage.padding(horizontal = 12.dp, vertical = 8.dp)) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.phase == CameraPhase.OPENING || state.phase == CameraPhase.WAITING_FOR_SURFACE,
                    enter = fadeIn(tween(120, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(260, easing = FastOutSlowInEasing)),
                ) {
                    Box(Modifier.fillMaxSize().background(BgCanvas.copy(alpha = 0.42f)))
                }
                if (status.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .heightIn(max = 174.dp)
                            .irisSurface(
                                fill = if (errors.isEmpty()) ScrimHud else AccentRecordContainer,
                                borderColor = if (errors.isEmpty()) BorderStrong else AccentRecord,
                                cornerRadius = RadiusControl,
                            )
                            .clip(ControlShape)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = if (errors.isEmpty()) TextPrimary else AccentRecord,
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
                            .irisSurface(
                                fill = ScrimHud,
                                borderColor = AccentManual,
                                cornerRadius = 48.dp,
                                borderWidth = 1.5.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            countdown.toString(),
                            modifier = Modifier.orientedIcon(),
                            style = MaterialTheme.typography.displaySmall.copy(color = AccentManual),
                        )
                    }
                }
                val exposure = state.longExposureProgress
                if (exposure.active) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .irisSurface(
                                fill = ScrimHud,
                                borderColor = AccentPrimary,
                                cornerRadius = 50.dp,
                            )
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            exposure.targetDurationNs.exposingLabel(),
                            style = MaterialTheme.typography.labelLarge.copy(color = AccentPrimary),
                        )
                    }
                }
            }
            val activeSession = lutPreview
            val density = LocalDensity.current
            var lensHeight by remember { mutableStateOf(0.dp) }
            var dockHeight by remember { mutableStateOf(0.dp) }
            if (lens != null) {
                Box(overlayStage, contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.onSizeChanged { lensHeight = with(density) { it.height.toDp() } }) {
                        val limit = lens.videoZoomLimit
                        val showZoomDial = active == FinderPanel.Zoom && video && limit != null && state.liveAdjustments && !previewingLut
                        AnimatedContent(
                            targetState = showZoomDial,
                            transitionSpec = {
                                (fadeIn(tween(190, easing = FastOutSlowInEasing)) + slideInVertically(tween(200)) { it / 4 }) togetherWith
                                    (fadeOut(tween(140)) + slideOutVertically(tween(150)) { it / 4 })
                            },
                            label = "zoomOrLens",
                        ) { zoomMode ->
                            if (zoomMode && limit != null) {
                                val stops = state.unifiedZoomStops()
                                val halRange = state.continuousHalZoomRange()
                                VideoZoomDial(
                                    stops = stops,
                                    activeKey = state.selectedKey,
                                    limit = limit,
                                    localFactor = state.video.zoomTarget,
                                    locked = state.video.lensSelectionLocked || state.video.switchingTo != null,
                                    halRange = halRange,
                                    send = ::dispatch,
                                )
                            } else {
                                AnimatedVisibility(
                                    state.liveAdjustments && !previewingLut && active !is FinderPanel.Manual,
                                    enter = fadeIn(tween(190)) + slideInVertically(tween(200)) { it / 5 },
                                    exit = fadeOut(tween(140)),
                                ) { LensSelector(state, ::dispatch) }
                            }
                        }
                    }
                }
            }
            if (lens != null && activeSession == null) {
                Box(dock.pointerInput(Unit) { detectTapGestures { } }
                    .onSizeChanged { dockHeight = with(density) { it.height.toDp() } }) {
                    Controls(state, ::dispatch, mediaLoader, active, select, dismiss) {
                        reviewedUri = item?.uri
                        page = Utility.Review
                        dispatch(CameraIntent.RefreshLatestMedia)
                    }
                }
            } else if (activeSession != null) {
                Box(dock) {
                    LutPreviewBottomBar(
                        modifier = if (landscape) Modifier else Modifier.height(deck),
                        state = state,
                        session = activeSession,
                        onSelect = { lut ->
                            val bake = if (lut == activeSession.selectedLut) activeSession.selectedBake else state.preferences.bake
                            val next = activeSession.copy(selectedLut = lut, selectedBake = lut != null && bake, comparing = false)
                            lutPreview = next
                            next.restoreSelection(onIntent)
                        },
                        onCompareChange = ::compare,
                        onCancel = ::cancelPreview,
                        onDone = { compare(false); lutPreview = null },
                        onToggleBake = { bake ->
                            lutPreview = activeSession.copy(selectedBake = bake)
                            onIntent(CameraIntent.SetLutBakeIn(bake))
                        },
                        onToggleFavorite = { lut ->
                            val current = state.preferences.effectiveFavoriteLutIds
                            val next = if (lut.id in current) current - lut.id else current + lut.id
                            onIntent(CameraIntent.SaveSettings(state.preferences.copy(favoriteLutIds = next)))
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
            }
            if (lens != null) {
                val bottom = maxOf(deck + lensHeight, if (landscape || previewingLut) 0.dp else dockHeight)
                // A single measure pass places HUDs after the animated drawer, including exit frames.
                Column(Modifier.fillMaxSize().padding(top = top, end = panel, bottom = bottom)) {
                    if (!previewingLut) Column(Modifier.testTag("TopOverlay")) {
                        if (active == FinderPanel.Telemetry) TelemetryStrip(state)
                        ViewfinderDrawer(state, active, ::dispatch, dismiss)
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        val histogram = state.histogram
                        var meterHeight by remember { mutableStateOf(66.dp) }
                        val fits = maxHeight >= meterHeight
                        LaunchedEffect(recordingVideo, fits, active) {
                            if (recordingVideo && !fits && active != null && active !is FinderPanel.Manual) dismissCurrent()
                        }
                        // Reserve the upper right for audio. A changing zoom readout must never
                        // displace the format, pipeline or LUT controls under the user's finger.
                        val zoom = video && !previewingLut && state.liveAdjustments && state.video.settings != null &&
                            state.activeLens?.videoZoomLimit != null && status.isEmpty() && maxHeight >= 48.dp
                        val histogramFits = maxHeight >= if (zoom) 120.dp else 66.dp
                        Column(Modifier.align(if (video) Alignment.TopStart else Alignment.TopEnd)
                            .then(if (video && state.video.levels.isNotEmpty()) Modifier.fillMaxWidth(.48f) else Modifier),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AnimatedVisibility(
                                visible = zoom,
                                enter = fadeIn(tween(200)) + slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 4 },
                                exit = fadeOut(tween(140)) + slideOutHorizontally(tween(160)) { -it / 4 },
                            ) {
                                val wider = state.widerLensPill()
                                val stops = state.unifiedZoomStops()
                                val halRange = state.continuousHalZoomRange()
                                val displayZoom = effectiveDisplayZoom(stops, state.selectedKey, state.video.zoomTarget, halRange)
                                VideoZoomControls(
                                    displayZoom = displayZoom,
                                    localFactor = state.video.zoomTarget,
                                    enabled = state.video.switchingTo == null,
                                    expanded = active == FinderPanel.Zoom,
                                    halMode = halRange != null,
                                    widerLabel = wider?.label,
                                    switchWider = wider?.let { pill -> { dispatch(CameraIntent.SwitchLens(pill.key)) } },
                                    toggle = { select(FinderPanel.Zoom) },
                                ) {
                                    dispatch(CameraIntent.SetVideoZoom(1f))
                                }
                            }
                            if (histogram != null && state.monitoring.showHistogram && state.gpuAvailable && status.isEmpty() &&
                                state.countdownSec == null && histogramFits) {
                                LiveScope(histogram, state.monitoring.scopeMode, Modifier) {
                                    val modes = dev.iris.camera.ScopeMode.entries
                                    val next = modes[(modes.indexOf(state.monitoring.scopeMode) + 1) % modes.size]
                                    dispatch(CameraIntent.SetScopeMode(next))
                                }
                            }
                        }
                        if (video && state.video.levels.isNotEmpty()) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = recordingVideo || fits,
                                modifier = Modifier.align(Alignment.TopEnd),
                                enter = fadeIn(tween(200)) + slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { it / 4 },
                                exit = fadeOut(tween(140)) + slideOutHorizontally(tween(160)) { it / 4 },
                            ) {
                                Box(Modifier.wrapContentHeight(unbounded = true).onSizeChanged { meterHeight = with(density) { it.height.toDp() } }
                                    .testTag("AudioMeter")) { AudioMeter(state.video.levels) }
                            }
                        }
                    }
                }
            }
        }
        BackHandler(page != null) { page = null }
        AnimatedContent(page, transitionSpec = {
            (fadeIn() + slideInVertically { it / 32 }) togetherWith fadeOut()
        }, label = "Utility page") { screen ->
            Box(Modifier.fillMaxSize()) {
                when (screen) {
                    Utility.Settings -> SettingsSheet(state, onIntent) { page = null }
                    Utility.Review -> if (item != null && item.uri == reviewedUri && mediaLoader != null) {
                        QuickReviewSheet(item, mediaLoader, state.galleryError, onIntent) { page = null }
                    }
                    null -> Unit
                }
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
    review: () -> Unit,
) {
    val lens = state.activeLens ?: return
    val streaming = state.phase == CameraPhase.STREAMING
    val captures = supportedCaptureModes(lens, state.capture)
    val manual = active as? FinderPanel.Manual
    val modes = CameraMode.entries.filter { lens.supportsMode(it, state.gpuAvailable) }
    Column(Modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            if (streaming && !state.mode.creative && state.liveAdjustments) {
                ManualStrip(lens, manual, select, state.controls, state.telemetry?.capture,
                    state.gpuAvailable, state.monitoring.showFocusPeaking, onIntent)
            } else if (!state.mode.creative || !state.creative.busy) Spacer(Modifier.height(62.dp))
            if (manual == null && !state.creative.busy) {
                Box(Modifier.fillMaxWidth().height(62.dp), contentAlignment = Alignment.Center) {
                    if (modes.size > 1 && state.setupAvailable) ModeSwitcher(state.mode, modes, onIntent)
                }
            }
        }
        if (state.mode.creative && state.creative.busy) {
            CreativeProgress(state, onIntent)
        } else {
            ShutterRow(state, onIntent, mediaLoader, dismiss, review) {
                val ready = streaming && state.message == null && !state.presetBusy
                AnimatedContent(
                    targetState = state.mode,
                    transitionSpec = {
                        (fadeIn(tween(200, easing = FastOutSlowInEasing)) + scaleIn(tween(200), initialScale = 0.90f)) togetherWith
                            (fadeOut(tween(130)) + scaleOut(tween(130), targetScale = 0.90f))
                    },
                    label = "shutterMode",
                ) { mode ->
                    when (mode) {
                        CameraMode.PHOTO -> when {
                            state.countdownSec != null -> IrisActionButton("Cancel", icon = IrisIcons.Close, primary = false,
                                description = "Cancel self-timer") {
                                onIntent(CameraIntent.CancelSelfTimer)
                            }
                            captures.isNotEmpty() -> PhotoShutter(state.capture, captures, ready, onIntent)
                            streaming -> Text("Preview only", style = MaterialTheme.typography.labelMedium.copy(color = TextSecondary))
                        }
                        CameraMode.VIDEO -> VideoShutter(state.video, ready, onIntent)
                        else -> StartCreative(mode, ready, onIntent)
                    }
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

internal val CaptureMode.label: String get() = when (this) {
    CaptureMode.RAW_DNG -> "DNG"
    CaptureMode.CLEAN_JPEG -> "JPEG"
    CaptureMode.RAW_BURST -> "BURST"
}

internal fun supportedCaptureModes(lens: LensCapabilities, status: CaptureStatus?) =
    listOf(CaptureMode.RAW_DNG, CaptureMode.CLEAN_JPEG, CaptureMode.RAW_BURST).filter { mode ->
        (status == null || mode in status.availableModes) && when (mode) {
            CaptureMode.RAW_DNG, CaptureMode.RAW_BURST -> lens.rawSensorSupported
            CaptureMode.CLEAN_JPEG -> lens.jpegSupported
        }
    }

private enum class BurstPicker { LIMIT, STEP }

internal fun bracketSummary(limit: Int?, step: Float): String {
    if (step == 0f) return "Off"
    val offsets = BurstOptions.sequence(limit, step)
    val group = offsets.take(5).joinToString("  ") { if (it > 0) "+${it.short()}" else it.short() }
    val repeat = when {
        limit == null -> " · repeats"
        limit > 5 -> " · ×${limit / 5}"
        else -> ""
    }
    return "$group EV$repeat"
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
        SessionChoices(modes, status.mode, true, CaptureMode::label, enabled = !busy) { send(CameraIntent.SetCaptureMode(it)) }
        if (burstMode && status.mode in modes) {
            var picker by remember(busy, supportsAeb) { mutableStateOf<BurstPicker?>(null) }
            val limit = status.burstLimit
            val step = status.burstBracketEvStep
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IrisPillButton("Burst limit", "LIM ${limit ?: "∞"}", !busy, highlight = limit != null, accent = AccentManual) {
                    picker = BurstPicker.LIMIT
                }
                if (supportsAeb) {
                    val value = if (step == 0f) "OFF" else "${step.short()} EV"
                    IrisPillButton("Exposure bracketing", "AEB $value", !busy, highlight = step != 0f, accent = AccentManual) {
                        picker = BurstPicker.STEP
                    }
                }
            }
            if (supportsAeb && step != 0f) Text("Requested: ${bracketSummary(limit, step)}", style = ChipLabel, color = TextSecondary)
            when (picker) {
                BurstPicker.LIMIT -> PickerDialog("Burst limit", { picker = null }) {
                    BurstOptions.limits.forEach { count ->
                        Choice(count?.let { "$it frames" } ?: "Until stopped", count == limit,
                            if (supportsAeb && step != 0f) bracketSummary(count, step) else null) {
                            picker = null
                            if (count != limit) send(CameraIntent.SetBurstLimit(count))
                        }
                    }
                }
                BurstPicker.STEP -> PickerDialog("Exposure bracketing", { picker = null }) {
                    Text("Requested offsets from the first DNG. Sensor limits may reduce the range.", style = BodyRow, color = TextSecondary)
                    BurstOptions.evSteps.forEach { ev ->
                        Choice(if (ev == 0f) "Off" else "${ev.short()} EV step", ev == step,
                            if (ev == 0f) null else bracketSummary(limit, ev)) {
                            picker = null
                            if (ev != step) send(CameraIntent.SetBurstBracketEvStep(ev))
                        }
                    }
                }
                null -> Unit
            }
        }
    }
}

@Composable
private fun PhotoShutter(
    status: CaptureStatus, modes: List<CaptureMode>, ready: Boolean, send: (CameraIntent) -> Unit,
) {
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
    CaptureButton(description, enabled, status.bursting) { send(action) }
}

@Composable
internal fun CaptureButton(description: String, enabled: Boolean, stopping: Boolean = false,
    video: Boolean = false, onClick: () -> Unit) {
    val haptics = rememberTactileHaptics()
    val feedback = DialFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val targetColor = if (video) AccentRecord else TextPrimary
    val color by animateColorAsState(targetColor, tween(240, easing = FastOutSlowInEasing), label = "shutterColor")
    val ring by animateColorAsState(if (enabled) targetColor else TextDisabled, tween(200), label = "shutterRing")
    val pupil by animateDpAsState(if (stopping) 24.dp else 54.dp, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "shutterPupil")
    val corner by animateDpAsState(if (stopping) 7.dp else 27.dp, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow), label = "shutterCorner")
    Box(Modifier.size(80.dp).pressScale(interaction).clip(CircleShape)
        .semantics { contentDescription = description }
        .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button) {
            haptics.bump(feedback)
            onClick()
        }
        .border(1.5.dp, ring.copy(alpha = 0.9f), CircleShape)
        .padding(5.dp)
        .border(0.75.dp, ring.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(pupil)
            .background(if (enabled) color else TextDisabled, RoundedCornerShape(corner)))
    }
}

@Composable
private fun ShutterRow(
    state: CameraState,
    send: (CameraIntent) -> Unit,
    mediaLoader: MediaPreviewLoader?,
    dismiss: () -> Unit,
    review: () -> Unit,
    shutter: @Composable () -> Unit,
) {
    val still = state.capture
    val busy = state.busy
    var presetsOpen by remember(state.mode, busy, state.countdownSec != null) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(100.dp).background(ScrimHud).padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val item = state.latestMedia
            if (state.setupAvailable && item != null && mediaLoader != null) ReviewButton(item, mediaLoader, review)
            else if (still.bursting || (still.inFlight && still.mode == CaptureMode.RAW_BURST)) {
                Text("${still.burstFrameCount} SAVED",
                    style = MaterialTheme.typography.labelLarge.copy(color = AccentManual))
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
                        style = MaterialTheme.typography.labelSmall.copy(color = AccentManual, textAlign = TextAlign.Center))
                }
                else -> SquircleHudButton(
                    icon = IrisIcons.Presets,
                    description = "PRESET",
                    active = false,
                    enabled = !state.presetBusy && state.phase == CameraPhase.STREAMING,
                    accent = AccentPrimary,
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


@Composable
private fun TelemetryStrip(state: CameraState) {
    val data = state.telemetry
    val capture = data?.capture
    val source = when (data?.photoPreview) {
        PhotoPreviewSource.SENSOR_RAW -> "RAW"
        PhotoPreviewSource.DEVICE -> "ISP"
        null -> state.mode.name
    }
    val lines = capture?.copy(afState = compactAf(capture.afState))?.readout(state.activeLens?.aeCompensationStep)
        ?.replace("  ·  ", " ")?.replace("Focus ", "F ")?.lines().orEmpty()
    val optics = listOfNotNull(data?.focalLengthMm?.let { "${it.short()}mm" },
        data?.zoomRatio?.let { "${it.short()}×" }, data?.activeArray?.let { "${it.width}×${it.height}" })
    val extra = when (state.mode) {
        CameraMode.VIDEO -> state.video.readout()
        CameraMode.PHOTO -> state.capture.savedReadout()
        else -> state.creative.lastSavedPath?.substringAfterLast('/')
    }
    val scroll = rememberScrollState()
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).irisSurface(ScrimHud).clip(ControlShape)
        .horizontalScrollFade(scroll, ScrimHud).horizontalScroll(scroll).padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val output = data?.outputPhysicalId?.takeIf { data.activePhysicalId != null && it != data.activePhysicalId }
            ?.let { " · Output $it" }.orEmpty()
        val camera = "$source ${data?.openedId ?: "—"} / ID ${data?.activePhysicalId ?: data?.outputPhysicalId ?: "—"}$output"
        val columns = listOf(camera to optics.joinToString(" "), lines.getOrNull(0) to lines.getOrNull(1),
            lines.getOrNull(2) to lines.getOrNull(3)) + extra?.lines().orEmpty().chunked(2).map { it.first() to it.getOrNull(1) }
        columns.forEach { (first, second) ->
            Column {
                Text(first ?: "—", color = TextPrimary, style = TelemetryMono, maxLines = 1)
                Text(second.orEmpty(), color = TextSecondary, style = TelemetryMono, maxLines = 1)
            }
        }
    }
}

internal fun compactAf(state: String?) = when (state) {
    "PASSIVE_FOCUSED" -> "PASSIVE"
    "PASSIVE_SCAN", "ACTIVE_SCAN" -> "SCAN"
    "FOCUSED_LOCKED" -> "LOCKED"
    "NOT_FOCUSED_LOCKED", "PASSIVE_UNFOCUSED" -> "UNFOCUSED"
    "INACTIVE" -> "IDLE"
    else -> state
}

private fun Float.short() = toString().removeSuffix(".0")

@Composable
private fun Preview(spec: PreviewSpec, state: CameraState, onIntent: (CameraIntent) -> Unit,
                    viewfinderModifier: Modifier, dismissPanel: (() -> Unit)?) {
    val send by rememberUpdatedState(onIntent)
    val dismiss by rememberUpdatedState(dismissPanel)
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
    Box(Modifier.aspectRatio(ratio).then(viewfinderModifier).testTag("Viewfinder")) {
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
        if (dismissPanel != null) {
            // This tap handler shares the image's pinch parent, including on fixed-focus lenses.
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss?.invoke() } })
            return@Box
        }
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
                    val scale = state.video.zoomTarget / point.videoZoom
                    val c = Offset(((point.x - .5f) * scale + .5f) * this.size.width,
                        ((point.y - .5f) * scale + .5f) * this.size.height)
                    if (c.x !in 0f..this.size.width || c.y !in 0f..this.size.height) return@let
                    val s = 26.dp.toPx()
                    val r = 10.dp.toPx()
                    val ink = AccentPrimary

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
