package dev.iris.viewfinder

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.AudioCapabilities
import dev.iris.camera.AudioSettings
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.ColorProfile
import dev.iris.camera.Dimensions
import dev.iris.camera.MicSource
import dev.iris.camera.RecordingPhase
import dev.iris.camera.VideoCapabilities
import dev.iris.camera.VideoPipelineMode
import dev.iris.camera.VideoStatus
import java.math.BigDecimal
import java.util.Locale

private fun Dimensions.label() = "${width}×$height"
internal fun Int.mbps() = "${BigDecimal.valueOf(toLong(), 6).stripTrailingZeros().toPlainString()} Mbps"
private fun Int.khz() = "${(this / 1000f).toString().removeSuffix(".0")} kHz"
private fun Int.kbps() = "${this / 1000} kbps"
private fun ColorProfile.label() = when (this) {
    ColorProfile.REC_709 -> "Rec. 709"
    ColorProfile.HLG_10BIT -> "HLG 10-bit"
    ColorProfile.LOG -> "S-Log3"
}

private fun CameraMode.shortLabel() = when (this) {
    CameraMode.PHOTO -> "PHOTO"
    CameraMode.VIDEO -> "VIDEO"
    CameraMode.TIMELAPSE -> "LAPSE"
    CameraMode.LIGHT_PAINT -> "PAINT"
}

@Composable
internal fun ModeSwitcher(mode: CameraMode, choices: List<CameraMode>, enabled: Boolean, send: (CameraIntent) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (choice in choices) {
            val active = mode == choice
            IrisSegmentItem(
                label = choice.shortLabel(),
                selected = active,
                enabled = enabled,
                description = choice.name,
                compact = true,
                minWidthDp = 62,
            ) { if (!active) send(CameraIntent.SetMode(choice)) }
        }
    }
}

@Composable
internal fun Pill(
    title: String,
    value: String,
    enabled: Boolean,
    highlight: Boolean = false,
    badge: String? = null,
    open: () -> Unit,
) {
    IrisPillButton(title = title, value = value, enabled = enabled, highlight = highlight, badge = badge, onClick = open)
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
    val options = remember(caps, option.pipeline) { caps.options.filter { it.pipeline == option.pipeline } }
    val sizes = remember(options) { options.distinctBy { it.size }.sortedByDescending { it.openGate } }
    val combinations = remember(options, option.size) {
        options.filter { it.size == option.size }.map { it.profile to it.fps }.distinct()
    }
    val rates = remember(combinations) { combinations.map { it.second }.distinct().sorted() }
    val profiles = remember(combinations) { combinations.map { it.first }.distinct() }
    Row(
        modifier = Modifier.fillMaxWidth().background(Bench.Deck).horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        val gate = if (option.openGate) "OG " else ""
        IrisPillButton(Picker.SIZE.title, gate + option.size.label(), idle && sizes.size > 1, option.openGate) {
            picker = Picker.SIZE
        }
        IrisPillButton(Picker.FPS.title, "${option.fps}P", idle && rates.size > 1) { picker = Picker.FPS }
        IrisPillButton(Picker.BITRATE.title, settings.bitrate.mbps(), idle && option.bitrateRange.first < option.bitrateRange.last) {
            picker = Picker.BITRATE
        }
        val profile = when (option.profile) {
            ColorProfile.REC_709 -> "709"
            ColorProfile.HLG_10BIT -> "HLG"
            ColorProfile.LOG -> when (status.logAccepted) {
                true -> "SLOG3"
                false -> "SLOG3!"
                null -> "SLOG3…"
            }
        }
        IrisPillButton(Picker.PROFILE.title, profile, idle && profiles.size > 1, option.profile != ColorProfile.REC_709) {
            picker = Picker.PROFILE
        }
    }
    Hairline()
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
                Picker.BITRATE -> BitratePicker(option, settings.bitrate) {
                    choose(CameraIntent.SetVideoBitrate(it))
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
internal fun PickerDialog(title: String, dismiss: () -> Unit, content: @Composable () -> Unit) {
    CameraSheet(title, dismiss) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { content() }
    }
}

@Composable
internal fun Choice(label: String, active: Boolean, note: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    IrisRadioRow(label = label, selected = active, note = note, enabled = enabled, onClick = onClick)
}

@Composable
internal fun Group(title: String, choices: @Composable () -> Unit) {
    Column(Modifier.selectableGroup().padding(top = 10.dp)) {
        Text(
            text = title.uppercase(Locale.ROOT),
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
            style = MaterialTheme.typography.labelSmall.copy(color = Bench.Brass, letterSpacing = 1.6.sp),
        )
        Hairline()
        choices()
    }
}

@Composable
internal fun AudioPill(caps: AudioCapabilities, audio: AudioSettings, idle: Boolean, send: (CameraIntent) -> Unit) {
    var expanded by remember(caps, audio, idle) { mutableStateOf(false) }
    val rates = caps.ratesFor(audio.deviceId)
    val canEdit = caps.sources.size > 1 || caps.inputs.isNotEmpty() || rates.size > 1 || caps.bitrates.size > 1
    val source = when (audio.source) {
        MicSource.CAMCORDER -> "CAM"
        MicSource.MIC -> "MIC"
        MicSource.UNPROCESSED -> "RAW"
    }
    IrisPillButton("Audio", "$source ${audio.sampleRate.khz()}", idle && canEdit) { expanded = true }
    if (expanded) PickerDialog("Audio", dismiss = { expanded = false }) {
        fun choose(intent: CameraIntent.Video) {
            expanded = false
            send(intent)
        }
        Group("Mic source") {
            caps.sources.forEach { Choice(it.name, audio.source == it) { choose(CameraIntent.SetMicSource(it)) } }
        }
        if (caps.inputs.isNotEmpty()) Group("Preferred input") {
            Choice("System default", audio.deviceId == null) { choose(CameraIntent.SetAudioDevice(null)) }
            caps.inputs.forEach { Choice(it.name, it.id == audio.deviceId) { choose(CameraIntent.SetAudioDevice(it.id)) } }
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
internal fun VideoShutter(status: VideoStatus, ready: Boolean, send: (CameraIntent) -> Unit) {
    val recording = status.phase == RecordingPhase.RECORDING
    val idle = status.phase == RecordingPhase.IDLE
    val settings = status.settings
    val admitted = settings != null && (settings.option.profile != ColorProfile.LOG || status.logAccepted == true)
    val enabled = recording || (idle && ready && admitted)
    val interaction = remember { MutableInteractionSource() }
    val innerSize by animateDpAsState(if (idle) 52.dp else 24.dp, spring(stiffness = Spring.StiffnessMedium), label = "vSize")
    val innerRadius by animateDpAsState(if (idle) 26.dp else 2.dp, spring(stiffness = Spring.StiffnessMedium), label = "vRad")
    val innerColor by animateColorAsState(if (enabled) Bench.Vermilion else Bench.Raised, label = "vCol")
    Box(
        modifier = Modifier
            .size(74.dp)
            .pressScale(interaction)
            .clip(CircleShape)
            .border(2.dp, if (enabled) Bench.Bone else Bench.InkDim, CircleShape)
            .semantics {
                contentDescription = when (status.phase) {
                    RecordingPhase.RECORDING -> "Stop recording"
                    RecordingPhase.STOPPING -> "Saving recording"
                    RecordingPhase.IDLE -> "Start recording"
                }
            }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button) {
                send(if (recording) CameraIntent.StopRecording else CameraIntent.StartRecording)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(innerSize).background(innerColor, RoundedCornerShape(innerRadius)))
    }
}

@Composable
internal fun RecordingClock(status: VideoStatus) {
    val recording = status.phase == RecordingPhase.RECORDING
    val seconds = status.elapsedMs / 1000
    val clock = if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
    Row(
        modifier = Modifier.orientedIcon(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (recording) Box(Modifier.size(6.dp).background(Bench.Vermilion, CircleShape))
        Text(
            text = if (status.phase == RecordingPhase.STOPPING) "SAVING" else clock,
            style = MaterialTheme.typography.labelLarge.copy(
                color = if (recording) Bench.Vermilion else Bench.Bone,
                textAlign = TextAlign.Center,
            ),
        )
    }
}

internal fun VideoPipelineMode.label(main10: Boolean) = when (this) {
    VideoPipelineMode.RAW_ISP -> "RAW ISP"
    VideoPipelineMode.CLEAN_GPU -> if (main10) "CLEAN 10-BIT" else "CLEAN GPU"
}

internal fun VideoStatus.readout(): String? = buildList {
    val live = gpu
    if (live != null) {
        add("Live ${live.pipeline.label(false)} · ${live.outputBits}-bit · ${live.output.label()} · ${live.dropped} dropped")
    } else settings?.option?.let { option ->
        add("Target ${option.pipeline.label(option.main10)} · ${option.size.label()}")
    }
    if (settings?.option?.profile == ColorProfile.LOG && logAccepted != true) {
        add(if (logAccepted == false) "S-Log3 unavailable" else "Waiting for S-Log3 preview")
    }
    actual?.let { output ->
        val codec = output.mime.substringAfter('/').uppercase()
        val prefix = if (phase == RecordingPhase.IDLE) "Last" else "Encoder"
        add(listOfNotNull("$prefix ${output.size.label()}", codec, output.bitDepth?.let { "$it-bit" }).joinToString(" · "))
        val profile = output.profile?.takeUnless {
            it == ColorProfile.LOG && phase != RecordingPhase.IDLE && logAccepted != true
        }?.label()
        add(listOfNotNull(profile ?: "Profile unconfirmed", output.bitrate?.mbps()).joinToString(" · "))
        val audio = listOfNotNull(
            output.audioMime?.let { if (it == "audio/mp4a-latm") "AAC" else it.substringAfter('/') },
            output.sampleRate?.khz(), output.channels?.let { "$it ch" }, output.audioBitrate?.kbps(),
        )
        if (audio.isNotEmpty()) add(audio.joinToString(" · "))
    }
    if (phase == RecordingPhase.IDLE && error == null) lastSavedPath?.let { add("Saved ${it.substringAfterLast('/')}") }
}.takeIf { it.isNotEmpty() }?.joinToString("\n")
