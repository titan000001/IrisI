package dev.iris.viewfinder

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
)

internal fun CameraState.canBake() = activeLut != null && when (mode) {
    CameraMode.LIGHT_PAINT, CameraMode.TIMELAPSE -> false
    CameraMode.PHOTO -> capture.mode == CaptureMode.CLEAN_JPEG
    CameraMode.VIDEO -> video.settings?.option?.profile == ColorProfile.REC_709
}

@Composable
internal fun LookPills(
    state: CameraState,
    send: (CameraIntent) -> Unit,
    onOpenLutPreview: () -> Unit,
) {
    val idle = state.video.phase == RecordingPhase.IDLE && !state.capture.inFlight && !state.capture.bursting
    val option = state.video.settings?.option?.takeIf { state.mode == CameraMode.VIDEO }
    var sheet by remember(state.selectedKey, state.mode, idle) { mutableStateOf<Sheet?>(null) }
    Column(Modifier.fillMaxWidth().background(Bench.Deck)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (option != null && state.gpuAvailable) {
                IrisPillButton(
                    title = "Pipeline",
                    value = option.pipeline.label(option.main10),
                    enabled = idle,
                    highlight = option.pipeline == VideoPipelineMode.RAW_ISP,
                ) { sheet = Sheet.PIPELINE }
            }
            val sound = state.activeLens?.video?.audio
            val audio = state.video.settings?.audio
            if (option != null && sound != null && sound.sources.isNotEmpty() && audio != null) {
                AudioPill(sound, audio, idle, send)
            }
            if (state.mode == CameraMode.PHOTO) {
                val timer = state.preferences.selfTimerSec
                IrisPillButton(
                    title = "Self-timer",
                    value = if (timer == 0) "TMR" else "TMR ${timer}S",
                    enabled = idle,
                    highlight = timer > 0,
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
            if (state.gpuAvailable) {
                val name = state.activeLut?.name
                val badge = if (state.canBake() && state.lutBakeIn) "BAKE" else "MON"
                IrisPillButton(
                    title = "LUT",
                    value = name ?: "LUT OFF",
                    enabled = idle,
                    highlight = name != null,
                    badge = badge.takeIf { name != null },
                    onClick = onOpenLutPreview,
                )
            }
        }
        Hairline()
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
 * Minimal darkroom loupe header for full-screen live LUT previewing.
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
    Row(
        modifier = modifier.fillMaxWidth().background(Bench.Deck).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .semantics { contentDescription = "Cancel LUT preview" }
                .clickable(role = Role.Button, onClick = onCancel),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, contentDescription = null, tint = Bench.Bone, modifier = Modifier.orientedIcon().size(20.dp))
        }
        Row(
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Box(Modifier.size(5.dp).background(if (session.comparing) Bench.Bone else Bench.Brass, CircleShape))
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge.copy(
                    color = if (session.comparing) Bench.Bone else Bench.Brass,
                    letterSpacing = 1.6.sp,
                ),
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(Bench.Bone, SharpShape)
                .semantics { contentDescription = "Apply LUT" }
                .clickable(role = Role.Button, onClick = onApply),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = Bench.Void, modifier = Modifier.orientedIcon().size(20.dp))
        }
    }
}

/**
 * Flush darkroom filmstrip for full-screen live LUT previewing.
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
    Column(modifier = modifier.fillMaxWidth().background(Bench.Deck)) {
        Hairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LutPreviewChip("OFF", session.selectedLut == null) { onSelect(null) }
            state.luts.forEach { lut ->
                LutPreviewChip(lut.name, session.selectedLut == lut) { onSelect(lut) }
            }
        }
        Hairline(color = Bench.Hairline.copy(alpha = 0.6f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (session.selectedLut != null) {
                Box(
                    modifier = Modifier
                        .semantics {
                            contentDescription = "Hold to compare original"
                            stateDescription = if (session.comparing) "Showing original" else "Showing LUT"
                        }
                        .border(0.75.dp, if (session.comparing) Bench.Bone else Bench.HairlineStrong, SharpShape)
                        .background(if (session.comparing) Bench.Bone else Color.Transparent, SharpShape)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                onCompareChange(true)
                                waitForUpOrCancellation()
                                onCompareChange(false)
                            }
                        }
                        .sizeIn(minHeight = 36.dp)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "HOLD COMPARE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (session.comparing) Bench.Void else Bench.Bone,
                        ),
                    )
                }
                val canBake = state.canBake()
                val baked = canBake && state.lutBakeIn
                Box(
                    modifier = Modifier
                        .semantics { contentDescription = if (baked) "Bake in enabled" else "Preview only" }
                        .clickable(enabled = canBake, role = Role.Button) { onToggleBake(!baked) }
                        .sizeIn(minHeight = 36.dp)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (baked) "BAKE IN" else if (canBake) "MONITOR ONLY" else "MON ONLY",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = when {
                                !canBake -> Bench.InkDim
                                baked -> Bench.Brass
                                else -> Bench.Bone
                            },
                        ),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .semantics { contentDescription = "Import .cube" }
                    .clickable(role = Role.Button, onClick = onImportSingle)
                    .sizeIn(minHeight = 36.dp)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("+ .CUBE", style = MaterialTheme.typography.labelSmall.copy(color = Bench.Brass))
            }
            Box(
                modifier = Modifier
                    .semantics { contentDescription = "Import batch (.cube)" }
                    .clickable(role = Role.Button, onClick = onImportBatch)
                    .sizeIn(minHeight = 36.dp)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("++ BATCH", style = MaterialTheme.typography.labelSmall.copy(color = Bench.Brass))
            }
        }
    }
}

@Composable
private fun LutPreviewChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val fg by animateColorAsState(if (selected) Bench.Bone else Bench.InkMuted, label = "lutFg")
    val bar by animateColorAsState(if (selected) Bench.Brass else Bench.Hairline, label = "lutBar")
    Column(
        modifier = Modifier
            .semantics { contentDescription = label }
            .border(0.75.dp, if (selected) Bench.Brass.copy(alpha = 0.7f) else Bench.Hairline, SharpShape)
            .background(if (selected) Bench.BrassSoft else Bench.Recessed, SharpShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .sizeIn(minWidth = 64.dp, minHeight = 46.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = label.uppercase(Locale.ROOT),
            maxLines = 1,
            style = MaterialTheme.typography.labelMedium.copy(
                color = fg,
                fontSize = 10.sp,
                letterSpacing = 1.0.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
        )
        Box(Modifier.width(18.dp).height(1.5.dp).background(bar))
    }
}
