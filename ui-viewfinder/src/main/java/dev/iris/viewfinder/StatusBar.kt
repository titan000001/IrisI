package dev.iris.viewfinder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
import dev.iris.camera.TimelapseProfile
import dev.iris.camera.RecordingPhase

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

/** Sensor exposure comes exclusively from the latest result. Video format is the current target until frames arrive. */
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
    return StatusFields(label, format.orEmpty(), raw?.iso?.toString() ?: "—", raw?.exposureTimeNs?.shutter() ?: "—",
        batteryPercent?.takeIf { it in 0..100 },
        live?.dropped?.takeIf { mode == CameraMode.VIDEO && video.phase != RecordingPhase.IDLE } ?: 0L)
}

@Composable
internal fun StatusBar(state: CameraState, send: (CameraIntent) -> Unit) {
    val settings = remember { androidx.compose.runtime.mutableStateOf(false) }
    if (settings.value) SettingsSheet(state, send) { settings.value = false }
    val fields = state.statusFields()
    val expanded = state.telemetryExpanded
    val recording = state.video.phase == RecordingPhase.RECORDING || state.creative.busy || state.capture.bursting
    BoxWithConstraints(Modifier.fillMaxWidth().background(Color.Black)
        .semantics {
            contentDescription = "Pro status"
            stateDescription = if (expanded) "Expanded" else "Compact"
        }.clickable(role = Role.Button, onClickLabel = if (expanded) "Collapse telemetry" else "Expand telemetry") {
            send(CameraIntent.SetTelemetryExpanded(!expanded))
        }.sizeIn(minHeight = 48.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        val dense = maxWidth.value / LocalDensity.current.fontScale < 356f
        val type = Mono.copy(fontSize = if (dense) 10.sp else 11.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (dense) 5.dp else 8.dp)) {
            BasicText(fields.mode, Modifier.oriented(), maxLines = 1,
                style = type.copy(color = if (recording) Alert else Accent, fontWeight = FontWeight.Bold))
            BasicText(fields.format, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = type.copy(color = Secondary, textAlign = TextAlign.Center))
            BasicText("ISO${fields.iso.padStart(5)}", maxLines = 1, style = type)
            BasicText(fields.shutter.padStart(8), maxLines = 1, style = type)
            if (fields.health.isNotEmpty()) BasicText(fields.health, Modifier.semantics {
                if (fields.drops > 0) contentDescription = "${fields.drops} dropped frames"
            }, maxLines = 1, style = type.copy(color = if (fields.warning) Alert else Secondary))
            if (!state.busy) SettingsGear { settings.value = true }
            Canvas(Modifier.size(10.dp)) {
                val left = if (expanded) size.height * .72f else size.height * .28f
                val middle = Offset(center.x, size.height - left)
                drawLine(Secondary, Offset(0f, left), middle, 1.5.dp.toPx(), StrokeCap.Round)
                drawLine(Secondary, middle, Offset(size.width, left), 1.5.dp.toPx(), StrokeCap.Round)
            }
        }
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
    val shape = RoundedCornerShape(50)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        key(all, state.mode) {
            Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                lenses.forEach { pill ->
                    val active = pill.selected
                    val reason = pill.unavailable
                    Box(Modifier.semantics {
                        contentDescription = pill.label
                        stateDescription = reason ?: if (state.video.switchingTo == pill.key) "Switching" else "Available"
                    }
                        .clip(shape).selectable(active, enabled && reason == null, role = Role.RadioButton) {
                            send(CameraIntent.SwitchLens(pill.key))
                        }.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
                        val label = when {
                            reason != null -> "${pill.label} · $reason"
                            state.video.switchingTo == pill.key -> "${pill.label}…"
                            else -> pill.label
                        }
                        BasicText(label, Modifier.oriented()
                            .background(if (active) Accent else Color(0xD9161719), shape)
                            .padding(horizontal = 12.dp, vertical = 8.dp), maxLines = 1,
                            style = Mono.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                color = if (active) Color.Black else if (reason == null) Color.White else Secondary))
                    }
                }
            }
        }
        if (allowToggle) {
            val label = if (all) "OPT" else "ALL"
            Box(Modifier.semantics {
                contentDescription = if (all) "Show optical lenses" else "Show all physical lenses"
            }.clip(shape).clickable(role = Role.Button) { send(CameraIntent.SetShowAllPhysicalLenses(!all)) }
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
                BasicText(label, Modifier.oriented().background(Color.Black, shape).border(1.dp, Divider, shape)
                    .padding(horizontal = 9.dp, vertical = 7.dp), style = Mono.copy(color = Secondary, fontSize = 11.sp))
            }
        }
    }
}
