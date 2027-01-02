package dev.iris.viewfinder

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraPhase
import dev.iris.camera.CameraState
import dev.iris.camera.CaptureMode
import dev.iris.camera.FrameGuide
import dev.iris.camera.LightPaintBlendMode
import dev.iris.camera.PinnedShortcut
import dev.iris.camera.RecordingPhase
import dev.iris.camera.TimelapseProfile
import dev.iris.camera.VideoPipelineMode

/** Editors are mutually exclusive. Monitoring effects remain independent of the open editor. */
internal sealed interface FinderPanel {
    data object Monitor : FinderPanel
    data object Format : FinderPanel
    data object Source : FinderPanel
    data object Zoom : FinderPanel
    data object Timer : FinderPanel
    data object Telemetry : FinderPanel
    enum class Manual : FinderPanel { ISO, SS, MF, WB, EV }
}

internal fun FinderPanel?.toggle(next: FinderPanel) = next.takeUnless { it == this }

internal val CameraState.setupAvailable get() = !busy && !presetBusy && countdownSec == null
internal val CameraState.liveAdjustments get() = setupAvailable || video.phase == RecordingPhase.RECORDING

internal fun CameraState.formatSummary(): String? = when (mode) {
    CameraMode.PHOTO -> when (capture.mode) {
        CaptureMode.RAW_DNG -> "DNG"
        CaptureMode.CLEAN_JPEG -> "JPEG"
        CaptureMode.RAW_BURST -> "Burst ×${capture.burstLimit ?: "∞"}" +
            if (capture.burstBracketEvStep > 0) " AEB" else ""
    }
    CameraMode.VIDEO -> video.settings?.let { "${video.profileLabel()} · ${it.bitrate.mbps()}" }
    CameraMode.TIMELAPSE -> {
        val profile = if (creative.timelapseProfile == TimelapseProfile.LOG_10BIT) "Log" else "709"
        "${creative.timelapseIntervalMs / 1000}s · $profile"
    }
    CameraMode.LIGHT_PAINT -> if (creative.lightPaintBlendMode == LightPaintBlendMode.LIGHTEN) "Lighten" else "Additive"
}

private data class Quad(val label: String, val active: Boolean, val visible: Boolean, val onClick: () -> Unit)

internal fun Modifier.horizontalScrollFade(scrollState: ScrollState, fadeColor: Color, fadeWidth: Dp = 20.dp) = drawWithContent {
    drawContent()
    val width = minOf(fadeWidth.toPx(), size.width / 2)
    val rtl = layoutDirection == LayoutDirection.Rtl
    fun fade(left: Boolean) {
        val x = if (left) 0f else size.width - width
        val colors = listOf(fadeColor, fadeColor.copy(alpha = 0f))
        drawRect(Brush.horizontalGradient(if (left) colors else colors.reversed(), x, x + width),
            Offset(x, 0f), Size(width, size.height))
    }
    if (scrollState.canScrollForward) fade(rtl)
    if (scrollState.canScrollBackward) fade(!rtl)
}

@Composable
internal fun ViewfinderTools(
    state: CameraState,
    active: FinderPanel?,
    select: (FinderPanel) -> Unit,
    openLut: () -> Unit,
    send: (CameraIntent) -> Unit = {},
) {
    val lens = state.activeLens ?: return
    val photo = state.mode == CameraMode.PHOTO
    val stills = if (photo) supportedCaptureModes(lens, state.capture) else emptyList()
    val video = state.mode == CameraMode.VIDEO
    val compact = LocalDensity.current.fontScale >= 1.3f
    val format = state.formatSummary()?.takeIf { !photo || state.capture.mode in stills }
        ?.let { if (compact && video) it.replace(" Mbps", "M") else it }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val scroll = remember(state.mode, state.selectedKey, state.setupAvailable) { ScrollState(0) }
        Row(
            Modifier.padding(horizontal = 8.dp).clip(CapsuleShape).background(ScrimHud)
                .animateContentSize(tween(220, easing = FastOutSlowInEasing))
                .horizontalScrollFade(scroll, BgCanvas).horizontalScroll(scroll)
                .padding(horizontal = if (compact) 4.dp else 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IrisPillButton(
                title = "Monitoring tools",
                value = "TOOLS",
                enabled = true,
                highlight = active == FinderPanel.Monitor,
                icon = IrisIcons.Histogram,
                overlay = true,
            ) {
                select(FinderPanel.Monitor)
            }
            val pin = state.preferences.effectivePinnedShortcut
            if (pin != PinnedShortcut.NONE) {
                val (pinValue, pinActive, pinVisible, pinAction) = when (pin) {
                    PinnedShortcut.GRID -> Quad("GRID", state.monitoring.frameGuide != FrameGuide.NONE, true) {
                        val next = if (state.monitoring.frameGuide == FrameGuide.NONE) FrameGuide.GRID_3X3 else FrameGuide.NONE
                        send(CameraIntent.SetFrameGuide(next))
                    }
                    PinnedShortcut.PEAKING -> Quad("PEAK", state.monitoring.showFocusPeaking, state.gpuAvailable) {
                        send(CameraIntent.SetFocusPeaking(!state.monitoring.showFocusPeaking))
                    }
                    PinnedShortcut.ZEBRAS -> Quad("ZEBRA", state.monitoring.showZebras, state.gpuAvailable) {
                        send(CameraIntent.SetZebras(!state.monitoring.showZebras))
                    }
                    PinnedShortcut.FALSE_COLOR -> Quad("FALSE", state.monitoring.showFalseColor, state.gpuAvailable) {
                        send(CameraIntent.SetFalseColor(!state.monitoring.showFalseColor))
                    }
                    PinnedShortcut.LEVEL -> Quad("LVL", state.monitoring.showLeveler, state.deviceLevel != null) {
                        send(CameraIntent.SetLeveler(!state.monitoring.showLeveler))
                    }
                    PinnedShortcut.NONE -> Quad("", false, false) {}
                }
                if (pinVisible) {
                    IrisPillButton("Pinned shortcut: ${pin.label}", pinValue, true, pinActive, overlay = true) {
                        pinAction()
                    }
                }
            }
            if (state.setupAvailable) {
                if (format != null) {
                    val label = when (state.mode) {
                        CameraMode.PHOTO -> "Photo format"
                        CameraMode.VIDEO -> "Video format"
                        CameraMode.TIMELAPSE -> "Timelapse settings"
                        CameraMode.LIGHT_PAINT -> "Light painting blend"
                    }
                    val editable = !photo || stills.size > 1 || state.capture.mode == CaptureMode.RAW_BURST
                    val formatProfile = state.video.settings?.option?.profile.takeIf { video }
                    val formatAccent = when (formatProfile) {
                        dev.iris.camera.ColorProfile.LOG -> AccentManual
                        dev.iris.camera.ColorProfile.HLG_10BIT -> AccentPrimary
                        else -> AccentPrimary
                    }
                    val formatHighlight = active == FinderPanel.Format || (video && formatProfile != null && formatProfile != dev.iris.camera.ColorProfile.REC_709)
                    IrisPillButton(
                        title = label,
                        value = format,
                        enabled = editable && (state.phase == CameraPhase.STREAMING || state.phase == CameraPhase.ERROR),
                        highlight = formatHighlight,
                        accent = formatAccent,
                        overlay = true,
                    ) { select(FinderPanel.Format) }
                }
            }
            AnimatedVisibility(
                visible = state.setupAvailable && photo && stills.isNotEmpty(),
                enter = fadeIn(tween(180)) + expandHorizontally(tween(200)),
                exit = fadeOut(tween(130)) + shrinkHorizontally(tween(160)),
            ) {
                PhotoTimer(state, active == FinderPanel.Timer) { select(FinderPanel.Timer) }
            }
            AnimatedVisibility(
                visible = state.setupAvailable && video && state.video.settings != null,
                enter = fadeIn(tween(180)) + expandHorizontally(tween(200)),
                exit = fadeOut(tween(130)) + shrinkHorizontally(tween(160)),
            ) {
                val option = state.video.settings?.option
                val isRaw = option?.pipeline == VideoPipelineMode.RAW_ISP
                val source = when {
                    isRaw -> "RAW"
                    option?.main10 == true -> "10-bit"
                    else -> "8-bit"
                }
                IrisPillButton(
                    title = "Pipeline and audio",
                    value = source,
                    enabled = true,
                    highlight = isRaw || active == FinderPanel.Source,
                    icon = if (isRaw) IrisIcons.RawSensor else IrisIcons.Aperture,
                    badge = if (isRaw && option?.main10 == true) "10b" else null,
                    accent = if (isRaw) AccentManual else AccentPrimary,
                    overlay = true,
                ) {
                    select(FinderPanel.Source)
                }
            }
            AnimatedVisibility(
                visible = state.setupAvailable && (video || photo) && state.gpuAvailable,
                enter = fadeIn(tween(180)) + expandHorizontally(tween(200)),
                exit = fadeOut(tween(130)) + shrinkHorizontally(tween(160)),
            ) {
                LutShortcut(state, openLut)
            }
        }
    }
}

@Composable
internal fun ViewfinderDrawer(state: CameraState, active: FinderPanel?, send: (CameraIntent) -> Unit, dismiss: () -> Unit) {
    val lens = state.activeLens ?: return
    val stills = supportedCaptureModes(lens, state.capture)
    val visible = active == FinderPanel.Monitor || active == FinderPanel.Format ||
        active == FinderPanel.Source || active == FinderPanel.Timer
    var lastGuide by rememberSaveable { mutableStateOf(FrameGuide.GRID_3X3) }
    var last by remember(state.mode) { mutableStateOf<FinderPanel?>(null) }
    SideEffect { if (visible) last = active }
    IrisFloatingOverlayDrawer(visible) {
        when (if (visible) active else last) {
            FinderPanel.Timer -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TimerOptions(state.preferences.selfTimerSec, inline = true) {
                    if (it != state.preferences.selfTimerSec) send(CameraIntent.SaveSettings(state.preferences.copy(selfTimerSec = it)))
                    dismiss()
                }
                Text("Also sets the startup timer", style = ChipLabel, color = TextSecondary)
            }
            FinderPanel.Monitor -> MonitoringToolbar(state.monitoring, state.gpuAvailable, state.deviceLevel != null,
                lastGuide, { lastGuide = it }, send)
            FinderPanel.Source -> VideoSourcePills(state, send)
            FinderPanel.Format -> when (state.mode) {
                CameraMode.PHOTO -> {
                    val aeb = if (state.controls.manualExposure) lens.supportsManualExposure else lens.supportsEv
                    CaptureOptions(stills, state.capture, aeb, send)
                }
                CameraMode.VIDEO -> VideoPills(lens.video, state.video, send)
                else -> CreativeOptions(state, send)
            }
            else -> Unit
        }
    }
}

@Composable
internal fun PhotoTimer(state: CameraState, open: Boolean, toggle: () -> Unit) {
    val timer = state.preferences.selfTimerSec
    IrisPillButton("Self-timer", if (timer == 0) "OFF" else timerLabel(timer), state.setupAvailable,
        highlight = open || timer > 0, icon = IrisIcons.Timer, overlay = true,
        accent = if (timer > 0) AccentManual else AccentPrimary, onClick = toggle)
}

internal fun timerLabel(timer: Int) = if (timer == 0) "Off" else "${timer}s"

@Composable
internal fun TimerOptions(current: Int, inline: Boolean, choose: (Int) -> Unit) {
    SessionChoices(listOf(0, 2, 5, 10), current, inline, ::timerLabel, choose = choose)
}

@Composable
internal fun <T> SessionChoices(options: List<T>, current: T, inline: Boolean, label: (T) -> String, enabled: Boolean = true, choose: (T) -> Unit) {
    if (inline) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { item ->
                IrisSegmentItem(label(item), item == current, enabled = enabled, compact = true, minWidthDp = 58) { choose(item) }
            }
        }
    } else options.forEach { item -> Choice(label(item), item == current, enabled = enabled) { choose(item) } }
}
