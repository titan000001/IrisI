package dev.iris.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraState
import dev.iris.camera.CaptureMode
import dev.iris.camera.ColorProfile
import dev.iris.camera.LutAsset
import dev.iris.camera.VideoCodec
import dev.iris.camera.VideoPipelineMode

private enum class Sheet { PIPELINE, CODEC }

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
internal fun LutShortcut(state: CameraState, open: () -> Unit) {
    val active = state.activeLut != null
    val badge = if (state.canBake() && state.lutBakeIn) "BAKE" else "MON"
    IrisPillButton(
        title = "LUT",
        value = "LUT",
        overlay = true,
        enabled = state.setupAvailable,
        highlight = active,
        icon = IrisIcons.LutGrade,
        badge = badge.takeIf { active },
        accent = if (active) SpectrumWarm else AccentPrimary,
        onClick = open,
    )
}

@Composable
internal fun VideoSourcePills(state: CameraState, send: (CameraIntent) -> Unit) {
    val lockReason = state.videoSetupLockReason()
    val idle = lockReason == null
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
                value = option.pipeline.displayName(option.main10),
                enabled = idle,
                highlight = option.pipeline == VideoPipelineMode.RAW_ISP,
                icon = IrisIcons.Aperture,
                accent = AccentPrimary,
                disabledReason = lockReason ?: "Pipeline unavailable on this lens",
            ) { sheet = Sheet.PIPELINE }
        }
        val codecs = remember(state.activeLens, option?.pipeline) {
            state.activeLens?.video?.options.orEmpty()
                .filter { option == null || it.pipeline == option.pipeline }
                .map { it.codec }.distinct()
        }
        if (option != null && codecs.size > 1) {
            IrisPillButton(
                title = "Codec",
                value = option.codec.label,
                enabled = idle,
                highlight = option.codec != VideoCodec.HEVC,
                accent = AccentPrimary,
                disabledReason = lockReason ?: "Only one codec for this pipeline",
            ) { sheet = Sheet.CODEC }
        }
        val sound = state.activeLens?.video?.audio
        val audio = state.video.settings?.audio
        if (option != null && sound != null && sound.sources.isNotEmpty() && audio != null) {
            AudioPill(sound, audio, idle, send, disabledReason = lockReason)
        }
    }
    if (sheet == Sheet.PIPELINE) {
        PickerDialog("Pipeline", { sheet = null }) {
            val options = state.activeLens?.video?.options.orEmpty()
            if (option != null) PipelineChoices(options, option) { pipeline ->
                sheet = null
                if (pipeline != option.pipeline) send(CameraIntent.SetPipeline(pipeline))
            }
        }
    }
    if (sheet == Sheet.CODEC && option != null) {
        val codecs = state.activeLens?.video?.options.orEmpty()
            .filter { it.pipeline == option.pipeline }.map { it.codec }.distinct()
        PickerDialog("Video format (codec)", { sheet = null }) {
            codecs.forEach { codec ->
                Choice(codec.label, codec == option.codec, codec.explanation()) {
                    sheet = null
                    if (codec != option.codec) send(CameraIntent.SetCodec(codec))
                }
            }
        }
    }
}

@Composable
internal fun LutPreviewBottomBar(
    state: CameraState,
    session: LutPreviewSession,
    onSelect: (LutAsset?) -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    onCompareChange: (Boolean) -> Unit,
    onToggleBake: (Boolean) -> Unit,
    onImportSingle: () -> Unit,
    onImportBatch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val compare by rememberUpdatedState(onCompareChange)
    IrisDockedTray(modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("LUT · ${if (session.comparing) "Original" else session.selectedLut?.name ?: "OFF"}",
                Modifier.weight(1f), style = DialReadout, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IrisPillButton("Apply LUT", "DONE", true, highlight = true, onClick = onDone)
        }
        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { LutCard(null, session.selectedLut == null) { onSelect(null) } }
            items(state.luts, key = { it.id }) { lut -> LutCard(lut, session.selectedLut == lut) { onSelect(lut) } }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IrisPillButton("Cancel LUT", "Cancel", true, onClick = onCancel)
            if (session.selectedLut != null) {
                Box(
                    modifier = Modifier
                        .semantics {
                            contentDescription = "Hold to compare original"
                            stateDescription = if (session.comparing) "Showing original" else "Showing LUT"
                        }
                        .irisSurface(
                            fill = if (session.comparing) AccentPrimary else Surface2,
                            borderColor = if (session.comparing) AccentPrimary else BorderStrong,
                            cornerRadius = RadiusControl,
                        )
                        .clip(ControlShape)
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
                        .sizeIn(minHeight = 48.dp)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "HOLD COMPARE", maxLines = 1,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (session.comparing) BgCanvas else TextPrimary,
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
                    accent = AccentPrimary,
                ) { onToggleBake(!baked) }
            }
        }
        LutImportActions(onImportSingle, onImportBatch)
    }
}

@Composable
internal fun LutImportActions(single: () -> Unit, batch: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IrisActionButton("+ .CUBE", primary = false, modifier = Modifier.weight(1f), onClick = single)
        IrisActionButton("Batch Import", tonal = true, modifier = Modifier.weight(1.4f), onClick = batch)
    }
}

@Composable
private fun LutCard(lut: LutAsset?, selected: Boolean, onClick: () -> Unit) {
    val name = lut?.name ?: "OFF"
    val palette = lutPalette(lut)
    Column(Modifier.size(84.dp, 68.dp).irisChoice(selected)
        .selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = name },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(12.dp).background(Brush.horizontalGradient(palette)))
        Box(Modifier.weight(1f).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
            Text(name, color = if (selected) AccentPrimary else TextPrimary, style = MicroBadge,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
