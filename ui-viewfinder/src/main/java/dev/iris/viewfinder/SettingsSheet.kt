package dev.iris.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.AppSettings
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraState
import dev.iris.camera.CaptureMode
import dev.iris.camera.ColorProfile
import dev.iris.camera.FrameGuide
import dev.iris.camera.VolumeKeyMode
import java.util.Locale

@Composable
private fun SectionCard(index: String, title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp).semantics { heading() },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(index, style = MaterialTheme.typography.labelSmall.copy(color = IrisPalette.Cyan, letterSpacing = 1.2.sp))
            Text(
                title.uppercase(Locale.ROOT),
                style = MaterialTheme.typography.labelSmall.copy(color = IrisPalette.InkMuted, letterSpacing = 1.2.sp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .embossedSurface(
                    fill = IrisPalette.Raised,
                    borderColor = IrisPalette.Border,
                    cornerRadius = 20.dp,
                )
                .padding(horizontal = 10.dp, vertical = 4.dp),
            content = content,
        )
    }
}

@Composable
private fun SettingRow(label: String, action: Modifier, value: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }.then(action)
            .heightIn(min = 50.dp).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(color = IrisPalette.Ink),
        )
        value()
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, set: (Boolean) -> Unit) {
    SettingRow(label, Modifier.toggleable(value, role = Role.Switch, onValueChange = set)) {
        BenchSwitch(checked = value)
    }
}

@Composable
private fun <T> Select(
    label: String,
    value: T,
    options: List<T>,
    format: (T) -> String = { it.toString() },
    set: (T) -> Unit,
) {
    if (options.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    SettingRow(label, Modifier.clickable(role = Role.Button) { open = true }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = format(value).uppercase(Locale.ROOT),
                style = MaterialTheme.typography.labelMedium.copy(color = IrisPalette.Cyan),
            )
            Icon(IrisIcons.ChevronRight, contentDescription = null, tint = IrisPalette.InkMuted, modifier = Modifier.size(16.dp))
        }
    }
    if (open) PickerDialog(label, { open = false }) {
        options.forEach { item -> Choice(format(item), value == item) { open = false; set(item) } }
    }
}

@Composable
private fun RowDivider() = Hairline(color = IrisPalette.Border.copy(alpha = 0.5f))

@Composable
internal fun SettingsSheet(state: CameraState, send: (CameraIntent) -> Unit, dismiss: () -> Unit) {
    val s = state.preferences
    fun save(next: AppSettings) = send(CameraIntent.SaveSettings(next))
    CameraSheet("Settings", dismiss, fullScreen = true) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                "IRISI  ·  TACTILE LUMINOUS  ·  M3",
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall.copy(color = IrisPalette.InkMuted, letterSpacing = 1.4.sp),
            )
            listOfNotNull(state.settingsError, state.lookError).forEach { msg ->
                Text(
                    msg,
                    Modifier.fillMaxWidth().padding(top = 8.dp)
                        .embossedSurface(fill = IrisPalette.CoralSoft, borderColor = IrisPalette.Coral, cornerRadius = 16.dp)
                        .padding(12.dp),
                    style = MaterialTheme.typography.bodySmall.copy(color = IrisPalette.Coral),
                )
            }
            val lens = state.activeLens ?: return@Column
            val caps = lens.video
            val video = caps.options
            val defaults = remember(s, caps) { s.videoFor(caps) }
            val stills = CaptureMode.entries.filter {
                if (state.mode == CameraMode.PHOTO) it in state.capture.availableModes
                else if (it == CaptureMode.CLEAN_JPEG) lens.jpegSupported else lens.rawSensorSupported
            }
            val defaultStill = s.stillFor(stills)
            if ((defaultStill != null && defaultStill != s.still) || defaults?.let {
                    it.option.pipeline != s.pipeline || it.option.profile != s.profile || it.bitrate != s.bitrate ||
                        it.audio.source != s.mic || it.audio.sampleRate != s.rate || it.audio.bitrate != s.audioBitrate
                } == true) {
                Text("Showing the closest supported defaults for this lens. Your saved preferences are retained.",
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall.copy(color = IrisPalette.InkMuted))
            }

            SectionCard("01", "Capture & storage") {
                if (defaults != null) {
                    Select("Default capture mode", s.mode, listOf(CameraMode.PHOTO, CameraMode.VIDEO)) {
                        save(s.copy(mode = it))
                    }
                    RowDivider()
                }
                if (defaultStill != null) {
                    Select("Default still format", defaultStill, stills, { when (it) {
                    CaptureMode.RAW_DNG -> "DNG"
                    CaptureMode.CLEAN_JPEG -> "JPEG"
                    CaptureMode.RAW_BURST -> "BURST"
                    } }) { save(s.copy(still = it)) }
                    RowDivider()
                }
                Select("Self-timer", s.selfTimerSec, listOf(0, 2, 5, 10), { if (it == 0) "Off" else "${it}s" }) {
                    save(s.copy(selfTimerSec = it))
                }
                if (CaptureMode.CLEAN_JPEG in stills || lens.lightPaintSizes.isNotEmpty()) {
                    RowDivider()
                    Select("JPEG quality", s.jpegQuality, listOf(90, 95, 98, 100), { "$it%" }) {
                        save(s.copy(jpegQuality = it))
                    }
                }
                if (defaults != null) {
                    val option = defaults.option
                    val choices = video.filter { it.pipeline == option.pipeline }
                    RowDivider()
                    Select("Default video pipeline", option.pipeline, video.map { it.pipeline }.distinct(), {
                        it.label(video.any { candidate -> candidate.pipeline == it && candidate.main10 })
                    }) { save(s.copy(pipeline = it)) }
                    RowDivider()
                    Select("Default profile", option.profile, choices.map { it.profile }.distinct(), { when (it) {
                        ColorProfile.REC_709 -> "Rec.709"
                        ColorProfile.LOG -> "S-Log3 10-bit"
                        ColorProfile.HLG_10BIT -> "HLG 10-bit"
                    } }) { save(s.copy(profile = it)) }
                    RowDivider()
                    val rates = (option.bitratePresets + defaults.bitrate).distinct().sorted()
                    Select("Default video bitrate", defaults.bitrate, rates, { it.mbps() }) { save(s.copy(bitrate = it)) }
                }
            }

            SectionCard("02", "Controls & feedback") {
                Toggle("Haptic dial feedback", s.haptics) { save(s.copy(haptics = it)) }
                RowDivider()
                Select("Volume buttons", s.effectiveVolumeKeyMode, VolumeKeyMode.entries, { it.label }) {
                    save(s.copy(volumeKeyMode = it, volumeShutter = it == VolumeKeyMode.SHUTTER))
                }
                RowDivider()
                Toggle("Keep screen on in viewfinder", s.keepAwake) { save(s.copy(keepAwake = it)) }
            }

            SectionCard("03", "Optics & overlays") {
                if (state.map.lenses.size > 1) {
                    Toggle("Show all physical camera IDs", s.allLenses) { save(s.copy(allLenses = it)) }
                    RowDivider()
                }
                Select("Default zebra threshold", s.zebra, (70..100).toList(), { "$it% IRE" }) { save(s.copy(zebra = it)) }
                RowDivider()
                Select("Default frame guide", s.guide, FrameGuide.entries, { when (it) {
                    FrameGuide.NONE -> "Off"
                    FrameGuide.GRID_3X3 -> "Grid 3×3"
                    FrameGuide.GRID_GOLDEN -> "Golden ratio"
                    FrameGuide.CROSSHAIR -> "Crosshair"
                    FrameGuide.RATIO_2_39 -> "2.39∶1"
                    else -> it.name.removePrefix("RATIO_").replace('_', '∶')
                } }) { save(s.copy(guide = it)) }
                RowDivider()
                Toggle("Start with expanded telemetry HUD", s.expanded) { save(s.copy(expanded = it)) }
            }

            if (state.gpuAvailable) {
                SectionCard("04", "LUT library") {
                    Toggle("Bake into JPEG and Rec.709 by default", s.bake) { save(s.copy(bake = it)) }
                    state.luts.forEach { lut ->
                        RowDivider()
                        SettingRow(lut.name, Modifier.clickable {
                            send(CameraIntent.SelectLut(lut.takeUnless { it == state.activeLut }))
                        }) {
                            if (state.activeLut == lut) {
                                Text("ACTIVE", style = MaterialTheme.typography.labelSmall.copy(color = IrisPalette.Violet))
                            }
                            if (lut.id.startsWith("asset:")) {
                                Text("BUILT-IN", style = MaterialTheme.typography.labelSmall.copy(color = IrisPalette.InkMuted))
                            } else {
                                var confirm by remember(lut) { mutableStateOf(false) }
                                SheetAction("Remove", color = IrisPalette.Coral, icon = IrisIcons.Delete) { confirm = true }
                                if (confirm) CameraSheet("Remove ${lut.name}?", { confirm = false }) {
                                    IrisActionButton("Remove imported copy", IrisIcons.Delete, destructive = true) {
                                        confirm = false
                                        send(CameraIntent.RemoveLut(lut))
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IrisActionButton("+ .cube", primary = false) { send(CameraIntent.PickLut) }
                        IrisActionButton("Batch import", primary = true, description = "Import batch (.cube)") {
                            send(CameraIntent.PickLuts)
                        }
                    }
                }
            }

            if (defaults != null) {
                val audio = caps.audio
                SectionCard("05", "Pro audio") {
                    Select("Microphone", defaults.audio.source, audio.sources) { save(s.copy(mic = it)) }
                    RowDivider()
                    Select("Sample rate", defaults.audio.sampleRate, audio.sampleRates, { "${it / 1000.0} kHz" }) { save(s.copy(rate = it)) }
                    RowDivider()
                    Select("Audio bitrate", defaults.audio.bitrate, audio.bitrates, { "${it / 1000} kbps" }) { save(s.copy(audioBitrate = it)) }
                }
            }

            SectionCard("06", "Hardware diagnostics") {
                state.map.lenses.forEachIndexed { idx, item ->
                    if (idx > 0) RowDivider()
                    val id = item.physicalId ?: item.key
                    val raw = if (item.rawSensorSupported) "RAW" else "NO RAW"
                    val depth = when {
                        item.video.options.isEmpty() -> "NO VIDEO"
                        item.video.options.any { it.main10 } -> "10-BIT"
                        else -> "8-BIT"
                    }
                    val live = if (lens.key == item.key) " · ACTIVE" else ""
                    Text(
                        "${item.facing} · ID $id · $raw · $depth$live",
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = if (lens.key == item.key) Bench.Brass else Bench.InkMuted,
                        ),
                    )
                }
            }
        }
    }
}
