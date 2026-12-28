package dev.iris.viewfinder

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraState
import dev.iris.camera.CaptureMode
import dev.iris.camera.ColorProfile
import dev.iris.camera.LutAsset
import dev.iris.camera.RecordingPhase
import dev.iris.camera.VideoPipelineMode
import java.util.Locale

private enum class Sheet { PIPELINE }

internal data class LutPreviewSession(
    val initialLut: LutAsset?,
    val initialBake: Boolean,
    val selectedLut: LutAsset?,
    val comparing: Boolean = false,
    val selectedBake: Boolean = initialBake,
)

internal fun LutPreviewSession.restoreSelection(send: (CameraIntent) -> Unit) {
    send(CameraIntent.SelectLut(selectedLut))
    if (selectedLut != null) send(CameraIntent.SetLutBakeIn(selectedBake))
}

internal fun CameraState.canBake() = activeLut != null && when (mode) {
    CameraMode.LIGHT_PAINT, CameraMode.TIMELAPSE -> false
    CameraMode.PHOTO -> capture.mode == CaptureMode.CLEAN_JPEG
    CameraMode.VIDEO -> video.settings?.option?.profile == ColorProfile.REC_709
}

@Composable
internal fun PhotoTimer(state: CameraState, send: (CameraIntent) -> Unit) {
    val timer = state.preferences.selfTimerSec
    SquircleHudButton(
        icon = IrisIcons.Timer,
        description = "Self-timer",
        active = timer > 0,
        enabled = state.setupAvailable,
        accent = IrisPalette.Cyan,
        badge = if (timer > 0) "${timer}s" else null,
        stateLabel = if (timer == 0) "Off" else "${timer}s",
        size = 40.dp,
    ) {
        val next = when (timer) {
            0 -> 2
            2 -> 5
            5 -> 10
            else -> 0
        }
        send(CameraIntent.SaveSettings(state.preferences.copy(selfTimerSec = next)))
    }
}

@Composable
internal fun LutShortcut(state: CameraState, open: () -> Unit) {
    val active = state.activeLut != null
    val badge = if (state.canBake() && state.lutBakeIn) "BAKE" else "MON"
    IrisPillButton(
        title = "LUT",
        value = "LUT",
        enabled = state.setupAvailable,
        highlight = active,
        badge = badge.takeIf { active },
        accent = IrisPalette.Violet,
        onClick = open,
    )
}

@Composable
internal fun VideoSourcePills(state: CameraState, send: (CameraIntent) -> Unit) {
    val idle = state.video.phase == RecordingPhase.IDLE && !state.capture.inFlight && !state.capture.bursting
    val option = state.video.settings?.option?.takeIf { state.mode == CameraMode.VIDEO }
    var sheet by remember(state.selectedKey, state.mode, idle) { mutableStateOf<Sheet?>(null) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (option != null && state.gpuAvailable) {
            IrisPillButton(
                title = "Pipeline",
                value = option.pipeline.label(option.main10),
                enabled = idle,
                highlight = option.pipeline == VideoPipelineMode.RAW_ISP,
                icon = IrisIcons.Aperture,
                accent = IrisPalette.Cyan,
            ) { sheet = Sheet.PIPELINE }
        }
        val sound = state.activeLens?.video?.audio
        val audio = state.video.settings?.audio
        if (option != null && sound != null && sound.sources.isNotEmpty() && audio != null) {
            AudioPill(sound, audio, idle, send)
        }
    }
    if (sheet == Sheet.PIPELINE) {
        PickerDialog("Pipeline", { sheet = null }) {
            val options = state.activeLens?.video?.options.orEmpty()
            Group("Video source") {
                for (pipeline in VideoPipelineMode.entries) {
                    val available = options.filter { it.pipeline == pipeline }
                    val supported = available.isNotEmpty()
                    val tenBit = if (pipeline == option?.pipeline) option.main10 else available.any { it.main10 }
                    Choice(
                        pipeline.label(tenBit),
                        pipeline == option?.pipeline,
                        note = if (supported) null else "Unavailable on this lens",
                        enabled = supported,
                    ) {
                        sheet = null
                        if (pipeline != option?.pipeline) send(CameraIntent.SetPipeline(pipeline))
                    }
                }
            }
        }
    }
}

/**
 * Tactile floating top header for full-screen live LUT previewing.
 */
@Composable
internal fun LutPreviewTopBar(
    session: LutPreviewSession,
    onCancel: () -> Unit,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = when {
        session.comparing -> "ORIGINAL · BYPASS"
        session.selectedLut != null -> session.selectedLut.name.uppercase(Locale.ROOT)
        else -> "LUT OFF"
    }
    val accent = if (session.comparing) IrisPalette.Ink else IrisPalette.Violet
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .embossedSurface(
                fill = IrisPalette.GlassFill,
                borderColor = IrisPalette.Border,
                cornerRadius = 22.dp,
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IrisIconButton(IrisIcons.Close, "Cancel LUT preview", onClick = onCancel)
        Row(
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .luminousGlow(accent, enabled = true, radius = 4.dp, alpha = 0.7f, isCircle = true)
                    .background(accent, CircleShape)
            )
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge.copy(
                    color = accent,
                    letterSpacing = 1.0.sp,
                ),
            )
        }
        IrisIconButton(
            icon = IrisIcons.Check,
            description = "Apply LUT",
            active = true,
            accent = IrisPalette.Cyan,
            onClick = onApply,
        )
    }
}

/**
 * Tactile organic filmstrip bar for full-screen live LUT previewing.
 */
@Composable
internal fun LutPreviewBottomBar(
    state: CameraState,
    session: LutPreviewSession,
    onSelect: (LutAsset?) -> Unit,
    onCompareChange: (Boolean) -> Unit,
    onToggleBake: (Boolean) -> Unit,
    onImportSingle: () -> Unit,
    onImportBatch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val compare by rememberUpdatedState(onCompareChange)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .embossedSurface(
                fill = IrisPalette.Surface.copy(alpha = 0.94f),
                borderColor = IrisPalette.BorderStrong,
                cornerRadius = 24.dp,
            )
            .padding(vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LutPreviewChip("OFF", session.selectedLut == null) { onSelect(null) }
            state.luts.forEach { lut ->
                LutPreviewChip(lut.name, session.selectedLut == lut) { onSelect(lut) }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (session.selectedLut != null) {
                Box(
                    modifier = Modifier
                        .semantics {
                            contentDescription = "Hold to compare original"
                            stateDescription = if (session.comparing) "Showing original" else "Showing LUT"
                        }
                        .luminousGlow(IrisPalette.Cyan, enabled = session.comparing, radius = 8.dp, cornerRadius = 16.dp, alpha = 0.45f)
                        .embossedSurface(
                            fill = if (session.comparing) IrisPalette.Cyan else IrisPalette.Raised,
                            borderColor = if (session.comparing) IrisPalette.Cyan else IrisPalette.BorderStrong,
                            cornerRadius = 16.dp,
                        )
                        .clip(HudSquircle)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                compare(true)
                                try {
                                    waitForUpOrCancellation()
                                } finally {
                                    compare(false)
                                }
                            }
                        }
                        .sizeIn(minHeight = 36.dp)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "HOLD COMPARE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (session.comparing) IrisPalette.Void else IrisPalette.Ink,
                        ),
                    )
                }
                val canBake = state.canBake()
                val baked = canBake && state.lutBakeIn
                IrisPillButton(
                    title = if (baked) "Bake in enabled" else "Preview only",
                    value = if (baked) "BAKE IN" else if (canBake) "MONITOR ONLY" else "MON ONLY",
                    enabled = canBake,
                    highlight = baked,
                    accent = IrisPalette.Amber,
                ) { onToggleBake(!baked) }
            }
            IrisPillButton("Import .cube", "ADD .CUBE", true, highlight = true, accent = IrisPalette.Violet, onClick = onImportSingle)
            IrisPillButton("Import batch (.cube)", "+ BATCH", true, accent = IrisPalette.Violet, onClick = onImportBatch)
        }
    }
}

@Composable
private fun LutPreviewChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
    val fg by animateColorAsState(if (selected) IrisPalette.Violet else IrisPalette.InkSecondary, label = "lutFg")
    val bar by animateColorAsState(if (selected) IrisPalette.Violet else Color.Transparent, label = "lutBar")
    Column(
        modifier = Modifier
            .semantics { contentDescription = label }
            .luminousGlow(IrisPalette.Violet, enabled = selected, radius = 9.dp, cornerRadius = 16.dp, alpha = 0.45f)
            .embossedSurface(
                fill = if (selected) IrisPalette.RaisedActive else IrisPalette.Raised,
                borderColor = if (selected) IrisPalette.Violet.copy(alpha = 0.85f) else IrisPalette.Border,
                glowAccent = if (selected) IrisPalette.Violet else null,
                cornerRadius = 16.dp,
                borderWidth = if (selected) 1.2.dp else 0.85.dp,
            )
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.RadioButton) {
                haptics.click(hapticsOn)
                onClick()
            }
            .sizeIn(minWidth = 66.dp, minHeight = 46.dp)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label.uppercase(Locale.ROOT),
            maxLines = 1,
            style = MaterialTheme.typography.labelMedium.copy(
                color = fg,
                fontSize = 10.sp,
                letterSpacing = 0.7.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
        )
        Box(Modifier.width(18.dp).height(2.dp).background(bar, CapsuleShape))
    }
}
