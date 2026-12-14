package dev.iris.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.iris.camera.AudioCapabilities
import dev.iris.camera.AudioSettings
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.ColorProfile
import dev.iris.camera.Dimensions
import dev.iris.camera.MicSource
import dev.iris.camera.RecordingPhase
import dev.iris.camera.VideoCapabilities
import dev.iris.camera.VideoStatus
import java.math.BigDecimal
import java.util.Locale

private val PillShape = RoundedCornerShape(50)
private val Panel = Color(0xFF202020)
private val Red = Color(0xFFFF4848)
private val Label = TextStyle(color = Color.White, fontSize = 12.sp,
    fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)

private fun Dimensions.label() = "${width}×$height"
private fun Int.mbps() = "${BigDecimal.valueOf(toLong(), 6).stripTrailingZeros().toPlainString()} Mbps"
private fun Int.khz() = "${(this / 1000f).toString().removeSuffix(".0")} kHz"
private fun Int.kbps() = "${this / 1000} kbps"
private fun ColorProfile.label() = when (this) {
    ColorProfile.REC_709 -> "Rec. 709"
    ColorProfile.HLG_10BIT -> "HLG 10-bit"
    ColorProfile.LOG -> "LOG"
}

@Composable
internal fun ModeSwitcher(mode: CameraMode, enabled: Boolean, send: (CameraIntent) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup()) {
        for (choice in CameraMode.entries) {
            val active = mode == choice
            Box(Modifier.semantics { contentDescription = choice.name }
                .selectable(active, enabled = enabled, role = Role.RadioButton) {
                    if (!active) send(CameraIntent.SetMode(choice))
                }.sizeIn(minWidth = 80.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
                BasicText(choice.name, Modifier.background(if (active) Accent else Color.Transparent, PillShape)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                    style = Label.copy(color = if (active) Color.Black else Color.LightGray))
            }
        }
    }
}

@Composable
private fun Pill(title: String, value: String, enabled: Boolean, highlight: Boolean = false, open: () -> Unit) {
    Box(Modifier.semantics { contentDescription = title; stateDescription = value }
        .clickable(enabled, role = Role.Button, onClick = open)
        .sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
        BasicText(value, Modifier.background(Panel, PillShape).padding(horizontal = 10.dp, vertical = 6.dp),
            style = Label.copy(color = when {
                highlight -> Accent
                enabled -> Color.White
                else -> Color.LightGray
            }))
    }
}

private enum class Picker(val title: String) {
    SIZE("Resolution"), FPS("Frame rate"), BITRATE("Video bitrate"), PROFILE("Color profile")
}

@Composable
internal fun VideoPills(caps: VideoCapabilities, status: VideoStatus, send: (CameraIntent) -> Unit) {
    val settings = status.settings ?: return
    val option = settings.option
    val idle = status.phase == RecordingPhase.IDLE
    var picker by remember(caps, settings, idle) { mutableStateOf<Picker?>(null) }
    val sizes = remember(caps) { caps.options.distinctBy { it.size }.sortedByDescending { it.openGate } }
    val combinations = remember(caps, option.size) {
        caps.options.filter { it.size == option.size }.map { it.profile to it.fps }.distinct()
    }
    val rates = remember(combinations) { combinations.map { it.second }.distinct().sorted() }
    val profiles = remember(combinations) { combinations.map { it.first }.distinct() }
    val bitrates = remember(option) { option.bitratePresets }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val gate = if (option.openGate) "OPEN GATE\n" else ""
        Pill(Picker.SIZE.title, gate + option.size.label(), idle && sizes.size > 1, option.openGate) {
            picker = Picker.SIZE
        }
        Pill(Picker.FPS.title, "${option.fps} fps", idle && rates.size > 1) { picker = Picker.FPS }
        Pill(Picker.BITRATE.title, settings.bitrate.mbps(), idle && bitrates.size > 1) { picker = Picker.BITRATE }
        val profile = when (option.profile) {
            ColorProfile.REC_709 -> "709"
            ColorProfile.HLG_10BIT -> "HLG"
            ColorProfile.LOG -> when (status.logAccepted) {
                true -> "LOG"
                false -> "LOG rejected"
                null -> "LOG ?"
            }
        }
        Pill(Picker.PROFILE.title, profile, idle && profiles.size > 1) { picker = Picker.PROFILE }
    }
    val page = picker ?: return
    PickerDialog(page.title, dismiss = { picker = null }) {
        fun choose(intent: CameraIntent.Video) {
            picker = null
            send(intent)
        }
        Column(Modifier.selectableGroup()) {
            when (page) {
                Picker.SIZE -> sizes.forEach {
                    val name = (if (it.openGate) "OPEN GATE " else "") + it.size.label()
                    Choice(name, it.size == option.size) { choose(CameraIntent.SetVideoSize(it.size)) }
                }
                Picker.FPS -> rates.forEach { rate ->
                    val note = if ((option.profile to rate) !in combinations) "Changes profile" else null
                    Choice("$rate fps", rate == option.fps, note) { choose(CameraIntent.SetFrameRate(rate)) }
                }
                Picker.BITRATE -> bitrates.forEach {
                    Choice(it.mbps(), it == settings.bitrate) { choose(CameraIntent.SetVideoBitrate(it)) }
                }
                Picker.PROFILE -> profiles.forEach { profile ->
                    val note = if ((profile to option.fps) !in combinations) "Changes frame rate" else null
                    Choice(profile.label(), profile == option.profile, note) { choose(CameraIntent.SetProfile(profile)) }
                }
            }
        }
    }
}

@Composable
private fun PickerDialog(title: String, dismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().background(Color(0xFF111111), RoundedCornerShape(18.dp))
            .padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText(title, Modifier.weight(1f).padding(start = 10.dp),
                    style = Label.copy(fontSize = 17.sp, textAlign = TextAlign.Start))
                BasicText("Close", Modifier.clickable(role = Role.Button, onClick = dismiss).padding(16.dp),
                    style = Label.copy(color = Accent))
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { content() }
        }
    }
}

@Composable
private fun Choice(label: String, active: Boolean, note: String? = null, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().semantics { contentDescription = label }
        .selectable(active, role = Role.RadioButton, onClick = onClick)
        .sizeIn(minHeight = 48.dp)
        .background(if (active) Panel else Color.Transparent, RoundedCornerShape(12.dp))
        .padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
        Column {
            BasicText(label, style = Label.copy(color = if (active) Accent else Color.White,
                fontSize = 15.sp, textAlign = TextAlign.Start))
            if (note != null) BasicText(note, style = Label.copy(color = Accent, textAlign = TextAlign.Start))
        }
    }
}

@Composable
private fun Group(title: String, choices: @Composable () -> Unit) {
    Column(Modifier.selectableGroup()) {
        BasicText(title, Modifier.padding(start = 10.dp, top = 10.dp), style = Label.copy(color = Color.LightGray))
        choices()
    }
}

@Composable
private fun AudioPill(caps: AudioCapabilities, audio: AudioSettings, idle: Boolean, send: (CameraIntent) -> Unit) {
    var expanded by remember(caps, audio, idle) { mutableStateOf(false) }
    val rates = caps.ratesFor(audio.deviceId)
    val canEdit = caps.sources.size > 1 || caps.inputs.isNotEmpty() || rates.size > 1 || caps.bitrates.size > 1
    val source = when (audio.source) {
        MicSource.CAMCORDER -> "CAM"
        MicSource.MIC -> "MIC"
        MicSource.UNPROCESSED -> "UNPROC"
    }
    Pill("Audio", "$source · ${audio.sampleRate.khz()}\n${audio.bitrate.kbps()}", idle && canEdit) {
        expanded = true
    }
    if (expanded) PickerDialog("Audio", dismiss = { expanded = false }) {
        fun choose(intent: CameraIntent.Video) {
            expanded = false
            send(intent)
        }
        Group("Mic source") {
            caps.sources.forEach {
                Choice(it.name, audio.source == it) { choose(CameraIntent.SetMicSource(it)) }
            }
        }
        if (caps.inputs.isNotEmpty()) Group("Preferred input") {
            Choice("System default", audio.deviceId == null) { choose(CameraIntent.SetAudioDevice(null)) }
            caps.inputs.forEach {
                Choice(it.name, it.id == audio.deviceId) { choose(CameraIntent.SetAudioDevice(it.id)) }
            }
        }
        Group("Sample rate") {
            rates.forEach { Choice(it.khz(), it == audio.sampleRate) { choose(CameraIntent.SetSampleRate(it)) } }
        }
        Group("AAC bitrate") {
            caps.bitrates.forEach { Choice(it.kbps(), it == audio.bitrate) { choose(CameraIntent.SetAudioBitrate(it)) } }
        }
    }
}

@Composable
internal fun RecordBar(caps: VideoCapabilities, status: VideoStatus, ready: Boolean, send: (CameraIntent) -> Unit) {
    val recording = status.phase == RecordingPhase.RECORDING
    val idle = status.phase == RecordingPhase.IDLE
    val settings = status.settings
    val admitted = settings != null && (settings.option.profile != ColorProfile.LOG || status.logAccepted == true)
    val enabled = recording || (idle && ready && admitted)
    val seconds = status.elapsedMs / 1000
    val clock = if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
        else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (settings != null && caps.audio.sources.isNotEmpty()) AudioPill(caps.audio, settings.audio, idle, send)
        }
        Box(Modifier.size(72.dp).clip(CircleShape)
            .border(3.dp, if (enabled) Color.White else Color.Gray, CircleShape)
            .semantics { contentDescription = when (status.phase) {
                RecordingPhase.RECORDING -> "Stop recording"
                RecordingPhase.STOPPING -> "Saving recording"
                RecordingPhase.IDLE -> "Start recording"
            } }
            .clickable(enabled, role = Role.Button) {
                send(if (recording) CameraIntent.StopRecording else CameraIntent.StartRecording)
            }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(if (idle) 56.dp else 26.dp)
                .background(if (enabled) Red else Color.DarkGray, if (idle) CircleShape else RoundedCornerShape(5.dp)))
        }
        BasicText(if (status.phase == RecordingPhase.STOPPING) "Saving…" else clock, Modifier.weight(1f),
            style = Label.copy(color = if (recording) Red else Color.White,
                fontSize = 15.sp, fontFamily = FontFamily.Monospace))
    }
}

internal fun VideoStatus.readout(): String? = buildList {
    if (settings?.option?.profile == ColorProfile.LOG && logAccepted != true) {
        add(if (logAccepted == false) "LOG curve rejected" else "LOG curve unconfirmed")
    }
    actual?.let { output ->
        val codec = output.mime.substringAfter('/').uppercase()
        val prefix = if (phase == RecordingPhase.IDLE) "Last" else "Encoder"
        add(listOfNotNull("$prefix ${output.size.label()}", codec, output.bitDepth?.let { "$it-bit" }).joinToString(" · "))
        // A completed file has already passed curve inspection. A new preview is independent.
        val profile = output.profile?.takeUnless {
            it == ColorProfile.LOG && phase != RecordingPhase.IDLE && logAccepted != true
        }?.label()
        add(listOfNotNull(profile ?: "Profile unconfirmed", output.bitrate?.mbps()).joinToString(" · "))
        val audio = listOfNotNull(
            output.audioMime?.let { if (it == "audio/mp4a-latm") "AAC" else it.substringAfter('/') },
            output.sampleRate?.khz(), output.channels?.let { "$it ch" }, output.audioBitrate?.kbps()
        )
        if (audio.isNotEmpty()) add(audio.joinToString(" · "))
    }
    if (phase == RecordingPhase.IDLE && error == null) lastSavedPath?.let { add("Saved ${it.substringAfterLast('/')}") }
}.takeIf { it.isNotEmpty() }?.joinToString("\n")
