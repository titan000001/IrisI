package dev.iris.viewfinder

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraState
import dev.iris.camera.ColorProfile
import dev.iris.camera.Dimensions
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

internal fun CameraState.statusFields(): StatusFields {
    val raw = telemetry?.capture
    val live = video.gpu
    val option = video.settings?.option
    val format = when (mode) {
        CameraMode.PHOTO -> (telemetry?.activeArray ?: activeLens?.activeArray)?.pixels()
        CameraMode.VIDEO -> option?.let {
            val depth = live?.outputBits ?: if (it.main10) 10 else 8
            val gate = if (it.openGate) "OG " else ""
            "$gate${(live?.output ?: it.size).pixels()} ${it.fps}p ${depth}b"
        }
        CameraMode.TIMELAPSE -> preview?.outputSize?.let { size ->
            val depth = activeLens?.timelapseOptions?.firstOrNull {
                it.size == size && it.fps == creative.timelapseOutputFps &&
                    (it.profile == ColorProfile.LOG) == (creative.timelapseProfile == TimelapseProfile.LOG_10BIT)
            }?.let { if (it.main10) " 10b" else " 8b" }.orEmpty()
            "${size.pixels()} ${creative.timelapseOutputFps}p$depth"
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
internal fun StatusBar(state: CameraState, send: (CameraIntent) -> Unit) {
    val settings = remember { mutableStateOf(false) }
    if (settings.value) SettingsSheet(state, send) { settings.value = false }
    val fields = state.statusFields()
    val expanded = state.telemetryExpanded
    val recording = state.video.phase == RecordingPhase.RECORDING || state.creative.busy || state.capture.bursting
    val indexDot by animateColorAsState(if (recording) Bench.Vermilion else Bench.Brass, label = "dot")

    Column(Modifier.fillMaxWidth().background(Bench.Deck)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = "Pro status"
                    stateDescription = if (expanded) "Expanded" else "Compact"
                }
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (expanded) "Collapse telemetry" else "Expand telemetry",
                ) { send(CameraIntent.SetTelemetryExpanded(!expanded)) }
                .sizeIn(minHeight = 46.dp)
                .padding(start = 14.dp, end = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            val dense = maxWidth.value / LocalDensity.current.fontScale < 368f
            val monoStyle = MaterialTheme.typography.bodySmall.copy(
                fontSize = if (dense) 10.sp else 11.sp,
                fontWeight = FontWeight.Medium,
                color = Bench.Bone,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (dense) 6.dp else 10.dp),
            ) {
                Row(
                    modifier = Modifier.orientedIcon(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(6.dp).background(indexDot, CircleShape))
                    Text(
                        text = fields.mode,
                        maxLines = 1,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (recording) Bench.Vermilion else Bench.Bone,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp,
                        ),
                    )
                }
                Text(
                    text = fields.format,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = monoStyle.copy(color = Bench.InkMuted, textAlign = TextAlign.Center),
                )
                Text("ISO ${fields.iso}", maxLines = 1, style = monoStyle)
                Text(fields.shutter, maxLines = 1, style = monoStyle)
                if (fields.health.isNotEmpty()) {
                    Text(
                        text = fields.health,
                        modifier = Modifier.semantics {
                            if (fields.drops > 0) contentDescription = "${fields.drops} dropped frames"
                        },
                        maxLines = 1,
                        style = monoStyle.copy(color = if (fields.warning) Bench.Vermilion else Bench.InkMuted),
                    )
                }
                if (!state.busy && state.activeLens?.flashAvailable == true) {
                    val torch = state.controls.torchEnabled
                    IrisIconButton(
                        icon = if (torch) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                        description = if (torch) "Turn torch off" else "Turn torch on",
                        active = torch,
                        onClick = { send(CameraIntent.SetTorch(!torch)) },
                    )
                }
                if (!state.busy) {
                    IrisIconButton(Icons.Rounded.Settings, "Settings") { settings.value = true }
                }
            }
        }
        Hairline()
    }
}

@Composable
internal fun LensSelector(state: CameraState, send: (CameraIntent) -> Unit) {
    val lenses = state.lensPills
    if (lenses.isEmpty()) return
    val all = state.showAllPhysicalLenses
    val allowToggle = remember(state.map, state.mode, state.gpuAvailable) {
        state.map.lenses.count { it.routes.isNotEmpty() && it.supportsMode(state.mode, state.gpuAvailable) } > 1
    }
    val enabled = (!state.busy || state.video.phase == RecordingPhase.RECORDING) && !state.presetBusy
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x99000000))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        key(all, state.mode) {
            Row(
                modifier = Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                lenses.forEach { pill ->
                    val active = pill.selected
                    val reason = pill.unavailable
                    val bg by animateColorAsState(if (active) Bench.Bone else Color.Transparent, label = "lensBg")
                    val fg by animateColorAsState(
                        when {
                            active -> Bench.Void
                            reason != null -> Bench.InkDim
                            else -> Bench.Bone
                        },
                        label = "lensFg",
                    )
                    val label = when {
                        reason != null -> "${pill.label} · $reason"
                        state.video.switchingTo == pill.key -> "${pill.label}…"
                        else -> pill.label
                    }
                    Box(
                        modifier = Modifier
                            .semantics {
                                contentDescription = pill.label
                                stateDescription = reason ?: if (state.video.switchingTo == pill.key) "Switching" else "Available"
                            }
                            .selectable(active, enabled && reason == null, role = Role.RadioButton) {
                                send(CameraIntent.SwitchLens(pill.key))
                            }
                            .sizeIn(minWidth = 44.dp, minHeight = 44.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .orientedIcon()
                                .background(bg, CircleShape)
                                .border(
                                    width = if (active) 0.dp else 0.75.dp,
                                    color = if (active) Color.Transparent else Color(0x55EAE6DC),
                                    shape = CircleShape,
                                )
                                .sizeIn(minWidth = 38.dp, minHeight = 38.dp)
                                .padding(horizontal = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                maxLines = 1,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    color = fg,
                                    fontSize = 11.5.sp,
                                    letterSpacing = 0.2.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                ),
                            )
                        }
                    }
                }
            }
        }
        if (allowToggle) {
            Box(
                modifier = Modifier
                    .padding(start = 12.dp)
                    .semantics {
                        contentDescription = if (all) "Show optical lenses" else "Show all physical lenses"
                    }
                    .clickable(role = Role.Button) { send(CameraIntent.SetShowAllPhysicalLenses(!all)) }
                    .sizeIn(minWidth = 44.dp, minHeight = 44.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (all) "OPT" else "ALL",
                    modifier = Modifier.orientedIcon(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (all) Bench.Brass else Bench.Bone.copy(alpha = 0.75f),
                        letterSpacing = 1.6.sp,
                    ),
                )
            }
        }
    }
}
