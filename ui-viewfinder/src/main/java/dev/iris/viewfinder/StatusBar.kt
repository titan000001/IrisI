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
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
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
    send: (CameraIntent) -> Unit,
) {
    val settings = remember { mutableStateOf(false) }
    if (settings.value) SettingsSheet(state, send) { settings.value = false }
    val fields = state.statusFields()
    val recording = state.video.phase == RecordingPhase.RECORDING || state.creative.busy || state.capture.bursting
    val indexDot by animateColorAsState(if (recording) IrisPalette.Coral else IrisPalette.Cyan, label = "dot")

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .embossedSurface(
                fill = IrisPalette.GlassFill,
                borderColor = if (recording) IrisPalette.Coral.copy(alpha = 0.65f) else IrisPalette.Border,
                glowAccent = if (recording) IrisPalette.Coral else null,
                cornerRadius = 20.dp,
                borderWidth = 0.9.dp,
            )
            .clip(ContainerSquircle)
            .semantics {
                contentDescription = "Pro status"
                stateDescription = fields.mode + if (expanded) ", expanded" else ", compact"
            }
            .clickable(
                enabled = state.countdownSec == null,
                role = Role.Button,
                onClickLabel = if (expanded) "Collapse telemetry" else "Expand telemetry",
            ) { toggleTelemetry() }
            .sizeIn(minHeight = 48.dp)
            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        val scaledWidth = maxWidth.value / LocalDensity.current.fontScale
        val dense = scaledWidth < 360f
        val monoStyle = MaterialTheme.typography.bodySmall.copy(
            fontSize = if (dense) 9.5.sp else 10.5.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 13.sp,
            color = IrisPalette.Ink,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (dense) 5.dp else 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .background(indexDot.copy(alpha = 0.14f), CapsuleShape)
                    .border(0.75.dp, indexDot.copy(alpha = 0.55f), CapsuleShape)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .luminousGlow(indexDot, enabled = true, radius = 4.dp, alpha = 0.8f, isCircle = true)
                        .background(indexDot, CircleShape)
                )
                if (scaledWidth >= 285f) Text(
                    text = fields.mode,
                    maxLines = 1,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = indexDot,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp,
                    ),
                )
            }
            // Measure the space left by the actual actions and warnings. Drop optional
            // exposure readouts before allowing the format to wrap at word boundaries.
            BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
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
                        style = monoStyle.copy(color = IrisPalette.InkSecondary, textAlign = TextAlign.Center),
                    )
                    if (withShutter + gapPx + width(iso) <= availablePx) {
                        Text(iso, maxLines = 1, style = monoStyle.copy(color = IrisPalette.Amber))
                    }
                    if (withShutter <= availablePx) {
                        Text(fields.shutter, maxLines = 1, style = monoStyle.copy(color = IrisPalette.Cyan))
                    }
                }
            }
            if (fields.drops > 0 || fields.battery != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (fields.drops > 0) {
                        Text(
                            text = "↓" + fields.drops,
                            modifier = Modifier
                                .background(IrisPalette.Coral.copy(alpha = 0.18f), CapsuleShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .semantics { contentDescription = fields.drops.toString() + " dropped frames" },
                            maxLines = 1,
                            style = monoStyle.copy(color = IrisPalette.Coral, fontWeight = FontWeight.Bold),
                        )
                    }
                    fields.battery?.let { battery ->
                        Text(
                            text = "$battery%",
                            maxLines = 1,
                            style = monoStyle.copy(color = if (fields.lowBattery) IrisPalette.Coral else IrisPalette.InkMuted),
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
                    accent = IrisPalette.Cyan,
                    onClick = { send(CameraIntent.SetTorch(!torch)) },
                )
            }
            if (state.setupAvailable) {
                IrisIconButton(IrisIcons.Settings, "Settings", accent = IrisPalette.Violet) {
                    dismiss()
                    settings.value = true
                }
            }
        }
    }
}

/**
 * Tactile Lens Switcher: continuous organic capsule track with segmented touch targets
 * populated strictly from runtime-discovered `state.lensPills`, plus expandable Radial Lens Arc.
 */
@Composable
internal fun LensSelector(
    state: CameraState,
    radialOpen: Boolean,
    toggle: () -> Unit,
    send: (CameraIntent) -> Unit,
) {
    val lenses = state.lensPills
    if (lenses.isEmpty()) return
    val all = state.showAllPhysicalLenses
    val allowToggle = remember(state.map, state.mode, state.gpuAvailable) {
        state.map.lenses.count { it.routes.isNotEmpty() && it.supportsMode(state.mode, state.gpuAvailable) } > 1
    }
    val enabled = state.liveAdjustments && state.video.switchingTo == null
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (radialOpen && lenses.size > 1) {
            val selectedIdx = lenses.indexOfFirst { it.selected }.coerceAtLeast(0)
            RadialLensArc(
                labels = lenses.map { it.label },
                selectedIndex = selectedIdx,
                enabledFlags = lenses.map { enabled && it.unavailable == null },
                onSelect = { idx -> send(CameraIntent.SwitchLens(lenses[idx].key)) },
                onDismiss = toggle,
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val scroll = remember(all, state.mode) { ScrollState(0) }
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .embossedSurface(
                            fill = IrisPalette.GlassFill,
                            borderColor = IrisPalette.Border,
                            cornerRadius = 50.dp,
                            borderWidth = 0.9.dp,
                        )
                        .padding(3.dp)
                        .horizontalScroll(scroll)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    lenses.forEach { pill ->
                        val active = pill.selected
                        val reason = pill.unavailable
                        val fg by animateColorAsState(
                            when {
                                active -> IrisPalette.Cyan
                                reason != null -> IrisPalette.InkDim
                                else -> IrisPalette.InkSecondary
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
                                .luminousGlow(
                                    color = IrisPalette.Cyan,
                                    enabled = active,
                                    radius = 8.dp,
                                    cornerRadius = 50.dp,
                                    alpha = 0.45f,
                                )
                                .then(
                                    if (active) {
                                        Modifier.embossedSurface(
                                            fill = IrisPalette.RaisedActive,
                                            borderColor = IrisPalette.Cyan.copy(alpha = 0.85f),
                                            glowAccent = IrisPalette.Cyan,
                                            cornerRadius = 50.dp,
                                            borderWidth = 1.dp,
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clip(CapsuleShape)
                                .semantics {
                                    contentDescription = pill.label
                                    stateDescription = reason ?: if (state.video.switchingTo == pill.key) "Switching" else "Available"
                                }
                                .selectable(active, enabled && reason == null, role = Role.RadioButton) {
                                    haptics.click(hapticsOn)
                                    send(CameraIntent.SwitchLens(pill.key))
                                }
                                .sizeIn(minWidth = 44.dp, minHeight = 36.dp)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                maxLines = 1,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = fg,
                                    fontSize = 11.sp,
                                    letterSpacing = 0.3.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                ),
                            )
                        }
                    }
                }
                if (lenses.size > 1) {
                    Box(
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .size(36.dp)
                            .embossedSurface(
                                fill = IrisPalette.GlassFill,
                                borderColor = IrisPalette.Border,
                                cornerRadius = 13.dp,
                            )
                            .clip(RoundedCornerShape(13.dp))
                            .clickable(enabled = enabled, role = Role.Button) {
                                haptics.click(hapticsOn)
                                toggle()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            IrisIcons.OpticalRings,
                            contentDescription = "Show lens wheel",
                            tint = IrisPalette.InkSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (allowToggle) {
                    Box(
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .embossedSurface(
                                fill = if (all) IrisPalette.RaisedActive else IrisPalette.GlassFill,
                                borderColor = if (all) IrisPalette.Amber.copy(alpha = 0.85f) else IrisPalette.Border,
                                glowAccent = if (all) IrisPalette.Amber else null,
                                cornerRadius = 13.dp,
                            )
                            .clip(RoundedCornerShape(13.dp))
                            .semantics {
                                contentDescription = if (all) "Show optical lenses" else "Show all physical lenses"
                            }
                            .clickable(role = Role.Button) {
                                haptics.click(hapticsOn)
                                send(CameraIntent.SetShowAllPhysicalLenses(!all))
                            }
                            .sizeIn(minWidth = 40.dp, minHeight = 36.dp)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (all) "OPT" else "ALL",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (all) IrisPalette.Amber else IrisPalette.InkSecondary,
                                letterSpacing = 0.8.sp,
                            ),
                        )
                    }
                }
            }
        }
    }
}
