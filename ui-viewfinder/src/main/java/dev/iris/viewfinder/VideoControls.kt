package dev.iris.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.iris.camera.AudioCapabilities
import dev.iris.camera.AudioSettings
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraState
import dev.iris.camera.ColorProfile
import dev.iris.camera.Dimensions
import dev.iris.camera.MicSource
import dev.iris.camera.RecordingPhase
import dev.iris.camera.VideoCapabilities
import dev.iris.camera.VideoOption
import dev.iris.camera.VideoPipelineMode
import dev.iris.camera.VideoStatus
import java.math.BigDecimal
import java.util.Locale

private fun Dimensions.label() = "${width}×$height"
internal fun Int.mbps() = "${BigDecimal.valueOf(toLong(), 6).stripTrailingZeros().toPlainString()} Mbps"
internal fun Int.khz() = "${this / 1000.0} kHz"
internal fun Int.kbps() = "${this / 1000} kbps"
internal fun ColorProfile.label() = when (this) {
    ColorProfile.REC_709 -> "Rec.709"
    ColorProfile.HLG_10BIT -> "HLG 10-bit"
    ColorProfile.LOG -> "S-Log3 10-bit"
}

private fun CameraMode.shortLabel() = when (this) {
    CameraMode.PHOTO -> "PHOTO"
    CameraMode.VIDEO -> "VIDEO"
    CameraMode.TIMELAPSE -> "LAPSE"
    CameraMode.LIGHT_PAINT -> "PAINT"
}

@Composable
internal fun ModeSwitcher(mode: CameraMode, choices: List<CameraMode>, send: (CameraIntent) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IrisSegmentedTrack(fill = ScrimHud) {
            for (choice in choices) {
                val active = mode == choice
                IrisSegmentItem(
                    label = choice.shortLabel(),
                    selected = active,
                    description = choice.name,
                    compact = true,
                    minWidthDp = 62,
                    accent = AccentPrimary,
                ) { if (!active) send(CameraIntent.SetMode(choice)) }
            }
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

internal fun VideoStatus.profileLabel() = when (settings?.option?.profile) {
    ColorProfile.REC_709 -> "709"
    ColorProfile.HLG_10BIT -> "HLG"
    ColorProfile.LOG -> when (logAccepted) {
        true -> "SLOG3"
        false -> "SLOG3!"
        null -> "SLOG3…"
    }
    null -> "—"
}

internal fun RecordingPhase.videoSetupLockReason(): String? = when (this) {
    RecordingPhase.RECORDING -> "Stop recording to change video settings"
    RecordingPhase.STOPPING -> "Saving recording · wait to change video settings"
    RecordingPhase.IDLE -> null
}

internal fun CameraState.videoSetupLockReason(): String? =
    video.phase.videoSetupLockReason() ?: when {
        capture.inFlight || capture.bursting -> "Wait for the current capture to finish"
        else -> null
    }

private enum class Picker(val title: String) {
    SIZE("Resolution"), FPS("Frame rate"), BITRATE("Video bitrate"), PROFILE("Color profile")
}

@Composable
internal fun VideoPills(caps: VideoCapabilities, status: VideoStatus, send: (CameraIntent) -> Unit) {
    val settings = status.settings ?: return
    val option = settings.option
    val lockReason = status.phase.videoSetupLockReason()
    val idle = lockReason == null
    var picker by remember(caps, settings, idle) { mutableStateOf<Picker?>(null) }
    val options = remember(caps, option.pipeline) { caps.options.filter { it.pipeline == option.pipeline } }
    val sizes = remember(options) { options.sortedByDescending { it.openGate }.distinctBy { it.size } }
    val combinations = remember(options, option.size) {
        options.filter { it.size == option.size }.map { it.profile to it.fps }.distinct()
    }
    val rates = remember(combinations) { combinations.map { it.second }.distinct().sorted() }
    val profiles = remember(combinations) { combinations.map { it.first }.distinct() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        val gate = if (option.openGate) "OG " else ""
        IrisPillButton(
            Picker.SIZE.title,
            gate + option.size.label(),
            idle && sizes.size > 1,
            highlight = option.openGate,
            accent = AccentPrimary,
            disabledReason = lockReason ?: "Only one resolution for this pipeline",
        ) { picker = Picker.SIZE }
        IrisPillButton(Picker.FPS.title, "${option.fps}P", idle && rates.size > 1,
            disabledReason = lockReason ?: "Only one frame rate for this resolution") { picker = Picker.FPS }
        IrisPillButton(Picker.BITRATE.title, settings.bitrate.mbps(), idle && option.bitrateRange.first < option.bitrateRange.last,
            disabledReason = lockReason ?: "Bitrate is fixed for this format") {
            picker = Picker.BITRATE
        }
        val profile = status.profileLabel()
        IrisPillButton(
            Picker.PROFILE.title,
            profile,
            idle && profiles.size > 1,
            highlight = option.profile != ColorProfile.REC_709,
            accent = AccentPrimary,
            disabledReason = lockReason ?: "Only one color profile for this resolution",
        ) { picker = Picker.PROFILE }
    }
    val page = picker ?: return
    PickerDialog(page.title, dismiss = { picker = null }) {
        fun choose(intent: CameraIntent.Video) {
            picker = null
            send(intent)
        }
        Column(Modifier.selectableGroup()) {
            when (page) {
                Picker.SIZE -> ResolutionChoices(sizes, options, option) { choose(CameraIntent.SetVideoSize(it)) }
                Picker.FPS -> rates.forEach { rate ->
                    val note = if ((option.profile to rate) !in combinations) "Changes profile" else null
                    Choice("$rate fps", rate == option.fps, note) { choose(CameraIntent.SetFrameRate(rate)) }
                }
                Picker.BITRATE -> BitratePicker(option, settings.bitrate) {
                    choose(CameraIntent.SetVideoBitrate(it))
                }
                Picker.PROFILE -> ProfileChoices(profiles, option.profile, note = {
                    if ((it to option.fps) !in combinations) "Changes frame rate" else null
                }) { choose(CameraIntent.SetProfile(it)) }
            }
        }
    }
}

@Composable
internal fun PickerDialog(title: String, dismiss: () -> Unit, content: @Composable () -> Unit) {
    IrisModalBottomSheet(title, dismiss) {
        content()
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
            modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 4.dp),
            style = SectionLabel.copy(color = TextSecondary),
        )
        choices()
    }
}

private fun VideoOption.groupName(): String {
    val w = maxOf(size.width, size.height)
    val h = minOf(size.width, size.height)
    return when {
        openGate -> "Open Gate"
        w * 9 == h * 16 -> "16:9 Widescreen"
        w * 3 == h * 4 -> "4:3 Standard"
        else -> "Other"
    }
}

@Composable
internal fun ResolutionChoices(sizes: List<VideoOption>, options: List<VideoOption>, current: VideoOption, choose: (Dimensions) -> Unit) {
    val groups = sizes.groupBy { it.groupName() }
    for (name in listOf("Open Gate", "16:9 Widescreen", "4:3 Standard", "Other")) {
        val group = groups[name] ?: continue
        Group(name) {
            group.sortedByDescending { it.size.width.toLong() * it.size.height }.forEach { item ->
                val (w, h) = item.size
                val label = when {
                    item.openGate && w * 3 == h * 4 -> "Open Gate 4:3"
                    item.openGate -> "Open Gate"
                    w == 3840 && h == 2160 -> "4K UHD"
                    w == 1920 && h == 1080 -> "1080p FHD"
                    w == 1280 && h == 720 -> "720p HD"
                    else -> "Custom"
                }
                val matching = options.filter { it.size == item.size && it.profile == current.profile }
                val note = when {
                    matching.isEmpty() -> "Changes profile"
                    matching.none { it.fps == current.fps } -> "Changes frame rate"
                    else -> null
                }
                IrisRadioRow(label, current.size == item.size, note, trailing = item.size.label()) { choose(item.size) }
            }
        }
    }
}

@Composable
internal fun ProfileChoices(profiles: List<ColorProfile>, current: ColorProfile,
    note: (ColorProfile) -> String? = { null }, choose: (ColorProfile) -> Unit) {
    listOf(ColorProfile.REC_709, ColorProfile.HLG_10BIT, ColorProfile.LOG).filter { it in profiles }.forEach { profile ->
        Choice(profile.label(), profile == current, note(profile)) { choose(profile) }
    }
}

internal fun VideoPipelineMode.displayName(tenBit: Boolean) = when (this) {
    VideoPipelineMode.CLEAN_GPU -> if (tenBit) "Clean 10-bit" else "Clean GPU"
    VideoPipelineMode.RAW_ISP -> "RAW ISP"
}

@Composable
internal fun PipelineChoices(options: List<VideoOption>, current: VideoOption, choose: (VideoPipelineMode) -> Unit) {
    for (mode in listOf(VideoPipelineMode.CLEAN_GPU, VideoPipelineMode.RAW_ISP)) {
        val available = options.filter { it.pipeline == mode }
        if (available.isEmpty()) continue
        val tenBit = if (current.pipeline == mode) current.main10 else available.any { it.main10 }
        val note = when {
            mode == VideoPipelineMode.RAW_ISP -> "Direct sensor RAW demosaic pipeline"
            tenBit -> "Hardware 10-bit ISP with clean color pipeline"
            else -> "Hardware ISP with clean color pipeline"
        }
        Choice(mode.displayName(tenBit), current.pipeline == mode, note) { choose(mode) }
    }
}

internal fun MicSource.label() = when (this) {
    MicSource.CAMCORDER -> "Camcorder"
    MicSource.MIC -> "Built-in Mic"
    MicSource.UNPROCESSED -> "Unprocessed"
}

@Composable
internal fun AudioPill(caps: AudioCapabilities, audio: AudioSettings, idle: Boolean, send: (CameraIntent) -> Unit,
    disabledReason: String? = null) {
    var expanded by remember(caps, idle) { mutableStateOf(false) }
    val rates = caps.ratesFor(audio.deviceId)
    val canEdit = caps.sources.isNotEmpty() && rates.isNotEmpty() && caps.bitrates.isNotEmpty()
    val rate = audio.sampleRate.khz().replace(".0 kHz", "kHz").replace(" kHz", "kHz")
    IrisPillButton("Pro Audio", rate, idle && canEdit, highlight = expanded, icon = IrisIcons.Mic,
        disabledReason = if (!idle) disabledReason ?: "Stop recording to change audio"
        else if (!canEdit) "Audio controls unavailable on this lens" else null) { expanded = true }
    if (expanded) IrisModalBottomSheet("Pro Audio", { expanded = false }) {
        Group("Microphone") {
            SessionChoices(caps.sources, audio.source, false, MicSource::label) { send(CameraIntent.SetMicSource(it)) }
        }
        if (caps.inputs.isNotEmpty()) Group("Preferred input") {
            InputChoices(caps, audio.deviceId) { send(CameraIntent.SetAudioDevice(it?.id)) }
        }
        if (rates.isNotEmpty()) Group("Sample rate") {
            SessionChoices(rates.sortedDescending(), audio.sampleRate, false, Int::khz) { send(CameraIntent.SetSampleRate(it)) }
        }
        if (caps.bitrates.isNotEmpty()) Group("Audio bitrate") {
            SessionChoices(caps.bitrates.sorted(), audio.bitrate, false, Int::kbps) { send(CameraIntent.SetAudioBitrate(it)) }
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
    val description = when (status.phase) {
        RecordingPhase.RECORDING -> "Stop recording"
        RecordingPhase.STOPPING -> "Saving recording"
        RecordingPhase.IDLE -> "Start recording"
    }
    CaptureButton(description, enabled, !idle, video = true) {
        send(if (recording) CameraIntent.StopRecording else CameraIntent.StartRecording)
    }
}

@Composable
internal fun RecordingClock(status: VideoStatus) {
    val recording = status.phase == RecordingPhase.RECORDING
    val seconds = status.elapsedMs / 1000
    val clock = if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
    Row(
        modifier = Modifier
            .irisSurface(
                fill = ScrimHud,
                borderColor = if (recording) AccentRecord.copy(alpha = 0.7f) else BorderSubtle,
                cornerRadius = 50.dp,
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (recording) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(AccentRecord, CircleShape),
            )
        }
        Text(
            text = if (status.phase == RecordingPhase.STOPPING) "SAVING" else clock,
            style = TelemetryMono.copy(
                color = if (recording) AccentRecord else TextPrimary,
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
        output.audioEndDeltaUs?.let { delta ->
            val direction = if (delta < 0) "earlier" else "later"
            if (output.audioTimingWarning) add("Audio ends " + kotlin.math.abs(delta) / 1000 + " ms $direction than video")
        }
    }
    if (phase == RecordingPhase.IDLE && error == null) lastSavedPath?.let { add("Saved ${it.substringAfterLast('/')}") }
}.takeIf { it.isNotEmpty() }?.joinToString("\n")
