package dev.iris.viewfinder

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraPhase
import dev.iris.camera.CameraState
import dev.iris.camera.CaptureMode
import dev.iris.camera.LightPaintBlendMode
import dev.iris.camera.RecordingPhase
import dev.iris.camera.TimelapseProfile
import dev.iris.camera.VideoPipelineMode

/** Editors are mutually exclusive. Monitoring effects remain independent of the open editor. */
internal sealed interface FinderPanel {
    data object Monitor : FinderPanel
    data object Format : FinderPanel
    data object Source : FinderPanel
    data object Lenses : FinderPanel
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

@Composable
internal fun ViewfinderTools(
    state: CameraState,
    active: FinderPanel?,
    select: (FinderPanel) -> Unit,
    send: (CameraIntent) -> Unit,
    openLut: () -> Unit,
) {
    val lens = state.activeLens ?: return
    val photo = state.mode == CameraMode.PHOTO
    val stills = if (photo) supportedCaptureModes(lens, state.capture) else emptyList()
    val video = state.mode == CameraMode.VIDEO
    val format = state.formatSummary()?.takeIf { !photo || state.capture.mode in stills }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val scroll = remember(state.mode, state.selectedKey, state.setupAvailable) { ScrollState(0) }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IrisPillButton("Monitoring tools", "Tools", true, active == FinderPanel.Monitor, icon = IrisIcons.Histogram) {
                select(FinderPanel.Monitor)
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
                    IrisPillButton(label, format, editable && (state.phase == CameraPhase.STREAMING || state.phase == CameraPhase.ERROR),
                        active == FinderPanel.Format, accent = IrisPalette.Amber) { select(FinderPanel.Format) }
                }
                if (photo && stills.isNotEmpty()) PhotoTimer(state, send)
                if (video && state.video.settings != null) {
                    val source = if (state.video.settings?.option?.pipeline == VideoPipelineMode.RAW_ISP) "RAW ISP" else "Clean"
                    IrisPillButton("Pipeline and audio", source, true, active == FinderPanel.Source, icon = IrisIcons.Mic) {
                        select(FinderPanel.Source)
                    }
                }
                if ((video || photo) && state.gpuAvailable) LutShortcut(state, openLut)
            }
        }
        when (active) {
            FinderPanel.Monitor -> MonitoringToolbar(state.monitoring, state.gpuAvailable, state.deviceLevel != null, send)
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
