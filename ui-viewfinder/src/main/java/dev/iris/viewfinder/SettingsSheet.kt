package dev.iris.viewfinder

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.*

@Composable
internal fun SettingsGear(open: () -> Unit) {
    Canvas(Modifier.size(44.dp).clip(CircleShape).semantics { contentDescription = "Settings" }
        .clickable(role = Role.Button, onClick = open).padding(11.dp)) {
        val unit = size.width / 22
        drawCircle(Color.White, 7 * unit, style = Stroke(2 * unit))
        drawCircle(Color.White, 2.5f * unit, style = Stroke(1.7f * unit))
        repeat(8) { rotate(it * 45f) {
            drawLine(Color.White, Offset(center.x, unit * 3), Offset(center.x, unit), 3 * unit, StrokeCap.Round)
        } }
    }
}

private val rowStyle = TextStyle(color = Color.White, fontSize = 15.sp, lineHeight = 20.sp)

@Composable private fun Section(title: String) {
    BasicText(title, Modifier.fillMaxWidth().padding(start = 8.dp, top = 22.dp, bottom = 6.dp)
        .semantics { heading() }, style = rowStyle.copy(color = Accent, fontWeight = FontWeight.SemiBold))
    Box(Modifier.fillMaxWidth().height(1.dp).background(Divider))
}

@Composable private fun SettingRow(label: String, action: Modifier, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().semantics { contentDescription = label }.then(action)
        .heightIn(min = 50.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(label, Modifier.weight(1f), style = rowStyle)
        value()
    }
}

@Composable private fun Toggle(label: String, value: Boolean, set: (Boolean) -> Unit) {
    SettingRow(label, Modifier.toggleable(value, role = Role.Switch, onValueChange = set)) {
        Box(Modifier.size(44.dp, 26.dp).background(if (value) Accent else Divider, CircleShape).padding(4.dp),
            contentAlignment = if (value) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(18.dp).background(if (value) Color.Black else Secondary, CircleShape))
        }
    }
}

@Composable private fun <T> Select(label: String, value: T, options: List<T>, format: (T) -> String = { it.toString() },
                                   set: (T) -> Unit) {
    if (options.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    SettingRow(label, Modifier.clickable(role = Role.Button) { open = true }) {
        BasicText((if (value in options) format(value) else "Choose") + "  ›", style = rowStyle.copy(color = Secondary))
    }
    if (open) PickerDialog(label, { open = false }) {
        options.forEach { item -> Choice(format(item), value == item) { open = false; set(item) } }
    }
}

@Composable
internal fun SettingsSheet(state: CameraState, send: (CameraIntent) -> Unit, dismiss: () -> Unit) {
    val s = state.preferences
    fun save(next: AppSettings) = send(CameraIntent.SaveSettings(next))
    CameraSheet("Settings", dismiss, fullScreen = true) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            BasicText("Iris1 v1.0", Modifier.padding(8.dp), style = Mono.copy(color = Secondary))
            listOfNotNull(state.settingsError, state.lookError).forEach { BasicText(it, style = rowStyle.copy(color = Alert)) }
            val lens = state.activeLens ?: return@Column
            val caps = lens.video
            val video = caps.options
            Section("Capture & storage")
            if (video.isNotEmpty()) Select("Default capture mode", s.mode, listOf(CameraMode.PHOTO, CameraMode.VIDEO)) {
                save(s.copy(mode = it))
            }
            val stills = CaptureMode.entries.filter {
                if (state.mode == CameraMode.PHOTO) it in state.capture.availableModes
                else if (it == CaptureMode.CLEAN_JPEG) lens.jpegSupported else lens.rawSensorSupported
            }
            Select("Default still format", s.still, stills, { when (it) {
                CaptureMode.RAW_DNG -> "DNG"
                CaptureMode.CLEAN_JPEG -> "JPEG"
                CaptureMode.RAW_BURST -> "BURST"
            } }) { save(s.copy(still = it)) }
            Select("Self-timer", s.selfTimerSec, listOf(0, 2, 5, 10), { if (it == 0) "Off" else "${it}s" }) {
                save(s.copy(selfTimerSec = it))
            }
            if (lens.jpegSupported) {
                Select("JPEG quality", s.jpegQuality, listOf(90, 95, 98, 100), { "$it%" }) {
                    save(s.copy(jpegQuality = it))
                }
            }
            val choices = video.filter { it.pipeline == s.pipeline }.ifEmpty { video }
            Select("Default video pipeline", s.pipeline, video.map { it.pipeline }.distinct(), { it.label(true) }) {
                save(s.copy(pipeline = it))
            }
            Select("Default profile", s.profile, choices.map { it.profile }.distinct(), { when (it) {
                ColorProfile.REC_709 -> "Rec.709"
                ColorProfile.LOG -> "S-Log3 10-bit"
                ColorProfile.HLG_10BIT -> "HLG 10-bit"
            } }) { save(s.copy(profile = it)) }
            val rates = choices.filter { it.profile == s.profile }.ifEmpty { choices }.flatMap { it.bitratePresets }
            Select("Default video bitrate", s.bitrate, rates.distinct().sorted(), { it.mbps() }) { save(s.copy(bitrate = it)) }
            Toggle("Haptic dial feedback", s.haptics) { save(s.copy(haptics = it)) }
            Select("Volume buttons", s.effectiveVolumeKeyMode, VolumeKeyMode.entries, { it.label }) {
                save(s.copy(volumeKeyMode = it, volumeShutter = it == VolumeKeyMode.SHUTTER))
            }
            Toggle("Keep screen on in viewfinder", s.keepAwake) { save(s.copy(keepAwake = it)) }
            Section("Optics & overlays")
            if (state.map.lenses.size > 1) Toggle("Show all physical camera IDs", s.allLenses) { save(s.copy(allLenses = it)) }
            Select("Default zebra threshold", s.zebra, (70..100).toList(), { "$it% IRE" }) { save(s.copy(zebra = it)) }
            Select("Default frame guide", s.guide, FrameGuide.entries, { when (it) {
                FrameGuide.NONE -> "Off"
                FrameGuide.GRID_3X3 -> "Grid 3×3"
                FrameGuide.GRID_GOLDEN -> "Golden ratio"
                FrameGuide.CROSSHAIR -> "Crosshair"
                FrameGuide.RATIO_2_39 -> "2.39∶1"
                else -> it.name.removePrefix("RATIO_").replace('_', '∶')
            } }) { save(s.copy(guide = it)) }
            Toggle("Start with expanded telemetry HUD", s.expanded) { save(s.copy(expanded = it)) }
            if (state.gpuAvailable) {
                Section("LUT manager")
                Toggle("Bake into JPEG and Rec.709 by default", s.bake) { save(s.copy(bake = it)) }
                state.luts.forEach { lut ->
                    SettingRow(lut.name, Modifier.clickable {
                        send(CameraIntent.SelectLut(lut.takeUnless { it == state.activeLut }))
                    }) {
                        if (state.activeLut == lut) BasicText("Active", style = Mono.copy(color = Accent))
                        if (lut.id.startsWith("asset:")) BasicText("Bundled", style = Mono.copy(color = Secondary))
                        else {
                            var confirm by remember(lut) { mutableStateOf(false) }
                            SheetAction("Remove", color = Alert) { confirm = true }
                            if (confirm) CameraSheet("Remove ${lut.name}?", { confirm = false }) {
                                SheetAction("Remove imported copy", color = Alert) {
                                    confirm = false
                                    send(CameraIntent.RemoveLut(lut))
                                }
                            }
                        }
                    }
                }
                SheetAction("Import .cube") { send(CameraIntent.PickLut) }
                SheetAction("Import batch (.cube)") { send(CameraIntent.PickLuts) }
            }
            if (video.isNotEmpty()) {
                val audio = caps.audio
                Section("Pro audio defaults")
                Select("Microphone", s.mic, audio.sources) { save(s.copy(mic = it)) }
                Select("Sample rate", s.rate, audio.sampleRates, { "${it / 1000.0} kHz" }) { save(s.copy(rate = it)) }
                Select("Audio bitrate", s.audioBitrate, audio.bitrates, { "${it / 1000} kbps" }) { save(s.copy(audioBitrate = it)) }
            }
            Section("Hardware diagnostics")
            state.map.lenses.forEach { item ->
                val id = item.physicalId ?: item.key
                val raw = if (item.rawSensorSupported) "RAW" else "No RAW"
                val depth = if (item.video.options.any { it.main10 }) "10-bit" else "No 10-bit"
                val live = if (lens.key == item.key) " · active" else ""
                BasicText("${item.facing} · ID $id · $raw · $depth$live", Modifier.padding(8.dp), style = Mono)
            }
        }
    }
}
