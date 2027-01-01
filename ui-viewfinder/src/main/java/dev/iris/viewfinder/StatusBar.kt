package dev.iris.viewfinder

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraState
import dev.iris.camera.ColorProfile
import dev.iris.camera.Dimensions
import dev.iris.camera.Facing
import dev.iris.camera.PhotoPreviewSource
import dev.iris.camera.RecordingPhase
import dev.iris.camera.TimelapseProfile

internal data class StatusFields(
    val mode: String,
    val format: String,
    val iso: String,
    val shutter: String,
    val battery: Int?,
    val drops: Long,
) {
    val lowBattery get() = battery != null && battery <= 15
    val warning get() = drops > 0 || lowBattery
    val health get() = listOfNotNull(drops.takeIf { it > 0 }?.let { "↓$it" }, battery?.let { "$it%" }).joinToString(" ")
}

private fun Dimensions.pixels() = "${width}×$height"

internal fun Dimensions.compactVideoPixels() = when {
    width == 3840 && height == 2160 -> "4K"
    width == 1920 && height == 1080 -> "1080p"
    width == 1280 && height == 720 -> "720p"
    else -> pixels()
}

internal fun CameraState.statusFields(): StatusFields {
    val raw = telemetry?.capture
    val live = video.gpu
    val option = video.settings?.option
    val format = when (mode) {
        CameraMode.PHOTO -> (capture.outputSize ?: telemetry?.activeArray ?: activeLens?.activeArray)?.pixels()
        CameraMode.VIDEO -> option?.let {
            val depth = live?.outputBits ?: if (it.main10) 10 else 8
            val gate = if (it.openGate) "OG " else ""
            "$gate${(live?.output ?: it.size).compactVideoPixels()} ${it.fps}p ${depth}b"
        }
        CameraMode.TIMELAPSE -> preview?.outputSize?.let { size ->
            val depth = activeLens?.timelapseOptions?.firstOrNull {
                it.size == size && it.fps == creative.timelapseOutputFps &&
                    (it.profile == ColorProfile.LOG) == (creative.timelapseProfile == TimelapseProfile.LOG_10BIT)
            }?.let { if (it.main10) " 10b" else " 8b" }.orEmpty()
            "${size.compactVideoPixels()} ${creative.timelapseOutputFps}p$depth"
        }
        CameraMode.LIGHT_PAINT -> preview?.outputSize?.pixels()
    }
    val label = when (mode) {
        CameraMode.TIMELAPSE -> "LAPSE"
        CameraMode.LIGHT_PAINT -> "PAINT"
        else -> mode.name
    }
    return StatusFields(
        label,
        format.orEmpty(),
        raw?.iso?.toString() ?: "—",
        raw?.exposureTimeNs?.shutter() ?: "—",
        batteryPercent?.takeIf { it in 0..100 },
        live?.dropped?.takeIf { mode == CameraMode.VIDEO && video.phase != RecordingPhase.IDLE } ?: 0L,
    )
}

@Composable
internal fun StatusBar(
    state: CameraState,
    expanded: Boolean,
    toggleTelemetry: () -> Unit,
    dismiss: () -> Unit,
    openSettings: () -> Unit,
    send: (CameraIntent) -> Unit,
) {
    val fields = state.statusFields()
    val option = state.video.settings?.option.takeIf { state.mode == CameraMode.VIDEO && state.setupAvailable }
    val options = remember(state.activeLens, option) {
        state.activeLens?.video?.options.orEmpty().filter { it.pipeline == option?.pipeline }
    }
    val sizes = remember(options) { options.sortedByDescending { it.openGate }.distinctBy { it.size } }
    val resolution = remember(option, sizes) { mutableStateOf(false) }
    val canResize = option != null && sizes.size > 1 && state.videoSetupLockReason() == null
    val shortcut = if (canResize) Modifier
        .semantics(mergeDescendants = true) {
            contentDescription = "Change video resolution"
            stateDescription = fields.format
        }
        .clickable(role = Role.Button) { dismiss(); resolution.value = true }
        .clearAndSetSemantics { }.height(48.dp) else if (state.countdownSec == null) {
        Modifier.height(48.dp).pointerInput(toggleTelemetry) { detectTapGestures { toggleTelemetry() } }
    } else Modifier
    if (resolution.value && option != null) PickerDialog("Resolution", { resolution.value = false }) {
        Column(Modifier.selectableGroup()) {
            ResolutionChoices(sizes, options, option) {
                resolution.value = false
                send(CameraIntent.SetVideoSize(it))
            }
        }
    }
    val source = when (state.telemetry?.photoPreview.takeIf { state.mode == CameraMode.PHOTO }) {
        PhotoPreviewSource.SENSOR_RAW -> "RAW"
        PhotoPreviewSource.DEVICE -> "ISP"
        null -> null
    }
    val recording = state.video.phase == RecordingPhase.RECORDING || state.creative.busy || state.capture.bursting
    val indexDot by animateColorAsState(if (recording) AccentRecord else AccentPrimary, label = "dot")

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .irisSurface(
                fill = ScrimHud,
                borderColor = if (recording) AccentRecord.copy(alpha = 0.65f) else androidx.compose.ui.graphics.Color.Transparent,
                cornerRadius = RadiusPill,
                borderWidth = 1.dp,
            )
            .clip(CapsuleShape)
            .sizeIn(minHeight = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Keep the telemetry and resolution hit regions independent.
        val statusAction = Modifier
            .semantics(mergeDescendants = true) {
                contentDescription = "Pro status"
                stateDescription = listOfNotNull(fields.mode, source, if (expanded) "expanded" else "compact").joinToString(", ")
            }
            .clickable(
                enabled = state.countdownSec == null,
                role = Role.Button,
                onClickLabel = if (expanded) "Collapse telemetry" else "Expand telemetry",
            ) { toggleTelemetry() }.clearAndSetSemantics { }
        val scaledWidth = (maxWidth - 12.dp).value / LocalDensity.current.fontScale
        val dense = scaledWidth < 360f
        val monoStyle = TelemetryMono.copy(
            fontSize = if (dense) 10.sp else 12.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = if (dense) 13.sp else 16.sp,
            color = TextPrimary,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.then(statusAction).sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
            Row(
                modifier = Modifier
                    .background(indexDot.copy(alpha = 0.14f), CapsuleShape)
                    .border(1.dp, indexDot.copy(alpha = 0.55f), CapsuleShape)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(indexDot, CircleShape)
                )
                Text(
                    text = source ?: if (scaledWidth >= 285f) fields.mode else when (state.mode) {
                        CameraMode.VIDEO -> "VID"
                        CameraMode.TIMELAPSE -> "LPS"
                        CameraMode.LIGHT_PAINT -> "PNT"
                        CameraMode.PHOTO -> "PHOTO"
                    },
                    maxLines = 1,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = indexDot,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp,
                    ),
                )
            }
            }
            // Measure the space left by the actual actions and warnings. Drop optional
            // exposure readouts before allowing the format to wrap at word boundaries.
            BoxWithConstraints(Modifier.weight(1f).then(shortcut), contentAlignment = Alignment.Center) {
                val availablePx = constraints.maxWidth
                val measurer = rememberTextMeasurer()
                val gap = 6.dp
                val gapPx = with(LocalDensity.current) { gap.roundToPx() }
                fun width(text: String) = measurer.measure(text, monoStyle, softWrap = false).size.width
                val iso = "ISO " + fields.iso
                val withShutter = width(fields.format) + gapPx + width(fields.shutter)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Text(
                        text = fields.format,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = monoStyle.copy(color = TextPrimary, textAlign = TextAlign.Center),
                    )
                    if (withShutter + gapPx + width(iso) <= availablePx) {
                        Text(iso, maxLines = 1, style = monoStyle.copy(color = if (state.controls.iso != null) AccentManual else TextPrimary))
                    }
                    if (withShutter <= availablePx) {
                        Text(fields.shutter, maxLines = 1, style = monoStyle.copy(color = if (state.controls.exposureTimeNs != null) AccentManual else TextPrimary))
                    }
                }
            }
            if (fields.drops > 0 || fields.battery != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (fields.drops > 0) {
                        Text(
                            text = "↓" + fields.drops,
                            modifier = Modifier
                                .background(AccentRecord.copy(alpha = 0.18f), CapsuleShape)
                                .padding(horizontal = 6.dp)
                                .semantics { contentDescription = fields.drops.toString() + " dropped frames" },
                            maxLines = 1,
                            style = monoStyle.copy(color = AccentRecord, fontWeight = FontWeight.Bold),
                        )
                    }
                    fields.battery?.let { battery ->
                        Text(
                            text = "$battery%",
                            maxLines = 1,
                            style = monoStyle.copy(color = if (fields.lowBattery) AccentManual else TextSecondary),
                        )
                    }
                }
            }
            if (state.setupAvailable && !state.mode.creative && state.activeLens?.flashAvailable == true) {
                val torch = state.controls.torchEnabled
                IrisIconButton(
                    icon = if (torch) IrisIcons.TorchOn else IrisIcons.TorchOff,
                    description = if (torch) "Turn torch off" else "Turn torch on",
                    active = torch,
                    accent = AccentPrimary,
                    onClick = { send(CameraIntent.SetTorch(!torch)) },
                )
            }
            if (state.setupAvailable) {
                IrisIconButton(IrisIcons.Settings, "Settings", accent = AccentPrimary) {
                    dismiss()
                    openSettings()
                }
            }
        }
    }
}

@Composable
internal fun LensSelector(state: CameraState, send: (CameraIntent) -> Unit) {
    val all = state.showAllPhysicalLenses
    val locked = state.mode == CameraMode.VIDEO && state.video.lensSelectionLocked
    val enabled = state.liveAdjustments && state.video.switchingTo == null
    val lenses = remember(state.map, state.mode, state.gpuAvailable) {
        state.map.lenses.filter { it.routes.isNotEmpty() && it.supportsMode(state.mode, state.gpuAvailable) }.associateBy { it.key }
    }
    if (state.lensPills.isEmpty()) return
    Row(Modifier.padding(8.dp).background(ScrimHud, CapsuleShape).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.weight(1f, fill = false).horizontalScroll(remember(all, state.mode) { ScrollState(0) }).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (pill in state.lensPills) {
                val lens = lenses[pill.key] ?: continue
                val focal = lens.focalLengthsMm.singleOrNull()?.takeIf { it.isFinite() && it > 0f }
                val label = when {
                    !all -> pill.label
                    lens.facing == Facing.FRONT -> "Front"
                    focal != null -> "${focal.toString().removeSuffix(".0")}mm"
                    else -> lens.facing.name.lowercase().replaceFirstChar { it.uppercase() }
                }
                val id = "ID ${lens.physicalId ?: lens.key}"
                val available = enabled && !locked && pill.unavailable == null
                val unavailable = when {
                    pill.unavailable != null -> pill.unavailable
                    locked && !pill.selected -> "Lens selection locked"
                    !enabled && !pill.selected -> "Preview unavailable"
                    else -> null
                }
                Column(Modifier.clip(CapsuleShape).background(if (pill.selected) AccentPrimary.copy(alpha = .16f) else androidx.compose.ui.graphics.Color.Transparent)
                    .semantics(mergeDescendants = true) {
                        contentDescription = if (all) "$label · $id" else label
                        unavailable?.let { stateDescription = it }
                    }.selectable(pill.selected, enabled = available, role = Role.RadioButton) {
                        if (!pill.selected) send(CameraIntent.SwitchLens(pill.key))
                    }.clearAndSetSemantics { }.sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(label, color = if (pill.selected) AccentPrimary else if (!available) TextDisabled else TextPrimary,
                        style = if (all) ChipLabel else TelemetryMono, maxLines = 1)
                    if (all) Text(id, color = TextSecondary, style = MicroBadge, maxLines = 1)
                }
            }
        }
        if (state.mode == CameraMode.VIDEO && (locked || state.lensPills.any { !it.selected && it.unavailable == null })) {
            IrisIconButton(if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                if (locked) "Unlock lens selection" else "Lock lens selection", locked, enabled, accent = AccentManual) {
                send(CameraIntent.SetLensSelectionLocked(!locked))
            }
        }
        if (lenses.size > 1 && state.setupAvailable && !locked) IrisPillButton("Show all physical lenses, also updates startup default", "ALL", enabled,
            highlight = all, accent = AccentManual, overlay = true) { send(CameraIntent.SetShowAllPhysicalLenses(!all)) }
    }
}
