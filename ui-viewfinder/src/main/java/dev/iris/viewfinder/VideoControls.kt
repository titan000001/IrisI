package dev.iris.viewfinder

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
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

/**
 * Floating organic capsule Mode Carousel with luminous glowing active pill.
 * Filtered strictly to modes supported by the active lens.
 */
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
        IrisSegmentedTrack {
            for (choice in choices) {
                val active = mode == choice
                val accent = when (choice) {
                    CameraMode.VIDEO -> IrisPalette.Coral
                    CameraMode.TIMELAPSE -> IrisPalette.Violet
                    CameraMode.LIGHT_PAINT -> IrisPalette.Amber
                    CameraMode.PHOTO -> IrisPalette.Cyan
                }
                IrisSegmentItem(
                    label = choice.shortLabel(),
                    selected = active,
                    description = choice.name,
                    compact = true,
                    minWidthDp = 62,
                    accent = accent,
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
            accent = IrisPalette.Cyan,
        ) { picker = Picker.SIZE }
        IrisPillButton(Picker.FPS.title, "${option.fps}P", idle && rates.size > 1) { picker = Picker.FPS }
        IrisPillButton(Picker.BITRATE.title, settings.bitrate.mbps(), idle && option.bitrateRange.first < option.bitrateRange.last) {
            picker = Picker.BITRATE
        }
        val profile = status.profileLabel()
        IrisPillButton(
            Picker.PROFILE.title,
            profile,
            idle && profiles.size > 1,
            highlight = option.profile != ColorProfile.REC_709,
            accent = IrisPalette.Violet,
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
                Picker.SIZE -> sizes.forEach {
                    val name = (if (it.openGate) "OPEN GATE " else "") + it.size.label()
                    val matching = options.filter { candidate -> candidate.size == it.size }
                    val note = when {
                        matching.none { candidate -> candidate.profile == option.profile } -> "Changes profile"
                        matching.none { candidate -> candidate.profile == option.profile && candidate.fps == option.fps } -> "Changes frame rate"
                        else -> null
                    }
                    Choice(name, it.size == option.size, note) { choose(CameraIntent.SetVideoSize(it.size)) }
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
            modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 4.dp),
            style = MaterialTheme.typography.labelSmall.copy(color = IrisPalette.Cyan, letterSpacing = 1.2.sp),
        )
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
    IrisPillButton("Audio", "$source ${audio.sampleRate.khz()}", idle && canEdit, icon = IrisIcons.Mic) { expanded = true }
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

/**
 * Multi-layered Coral Rose glowing Video Shutter button with pulsing outer wave ring while recording.
 */
@Composable
internal fun VideoShutter(status: VideoStatus, ready: Boolean, send: (CameraIntent) -> Unit) {
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
    val recording = status.phase == RecordingPhase.RECORDING
    val idle = status.phase == RecordingPhase.IDLE
    val settings = status.settings
    val admitted = settings != null && (settings.option.profile != ColorProfile.LOG || status.logAccepted == true)
    val enabled = recording || (idle && ready && admitted)
    val interaction = remember { MutableInteractionSource() }
    val innerSize by animateDpAsState(
        if (idle) 50.dp else 26.dp,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "vSize",
    )
    val innerRadius by animateDpAsState(
        if (idle) 25.dp else 8.dp,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "vRad",
    )
    val innerColor by animateColorAsState(if (enabled) IrisPalette.Coral else IrisPalette.Raised, label = "vCol")

    val infinite = rememberInfiniteTransition(label = "recPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulseVal",
    )

    Box(
        modifier = Modifier
            .size(80.dp)
            .pressScale(interaction)
            .semantics {
                contentDescription = when (status.phase) {
                    RecordingPhase.RECORDING -> "Stop recording"
                    RecordingPhase.STOPPING -> "Saving recording"
                    RecordingPhase.IDLE -> "Start recording"
                }
            }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button) {
                haptics.bump(hapticsOn)
                send(if (recording) CameraIntent.StopRecording else CameraIntent.StartRecording)
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(80.dp)) {
            val outerR = size.minDimension / 2f - 4.dp.toPx()
            val glowAlpha = if (recording) 0.55f * (pulse / 1.15f) else if (enabled) 0.35f else 0f
            if (glowAlpha > 0f) {
                drawIntoCanvas { canvas ->
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = IrisPalette.Coral.copy(alpha = glowAlpha).toArgb()
                        style = Paint.Style.STROKE
                        strokeWidth = 5.dp.toPx()
                        maskFilter = BlurMaskFilter(10.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
                    }
                    canvas.nativeCanvas.drawCircle(
                        center.x,
                        center.y,
                        if (recording) outerR * (0.94f + (pulse - 0.85f) * 0.25f) else outerR,
                        paint,
                    )
                }
            }
            // Embossed outer ring
            drawCircle(
                color = if (enabled) IrisPalette.Coral.copy(alpha = if (recording) 0.95f else 0.72f) else IrisPalette.BorderStrong,
                radius = outerR,
                style = Stroke(width = 2.6.dp.toPx()),
            )
            // Subtle inner dark ring
            drawCircle(
                color = IrisPalette.Recessed.copy(alpha = 0.7f),
                radius = outerR - 5.dp.toPx(),
            )
        }
        Box(
            Modifier
                .size(innerSize)
                .luminousGlow(IrisPalette.Coral, enabled = enabled, radius = 10.dp, cornerRadius = innerRadius, alpha = if (recording) 0.7f else 0.45f)
                .background(
                    brush = if (enabled) {
                        Brush.radialGradient(listOf(Color(0xFFFF6E9B), innerColor))
                    } else {
                        Brush.verticalGradient(listOf(IrisPalette.Raised, IrisPalette.Recessed))
                    },
                    shape = RoundedCornerShape(innerRadius),
                ),
        )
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
            .embossedSurface(
                fill = IrisPalette.GlassFill,
                borderColor = if (recording) IrisPalette.Coral.copy(alpha = 0.7f) else IrisPalette.Border,
                glowAccent = if (recording) IrisPalette.Coral else null,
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
                    .luminousGlow(IrisPalette.Coral, enabled = true, radius = 4.dp, alpha = 0.85f, isCircle = true)
                    .background(IrisPalette.Coral, CircleShape),
            )
        }
        Text(
            text = if (status.phase == RecordingPhase.STOPPING) "SAVING" else clock,
            style = MaterialTheme.typography.labelLarge.copy(
                color = if (recording) IrisPalette.Coral else IrisPalette.Ink,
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
