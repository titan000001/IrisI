package dev.iris.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraPhase
import dev.iris.camera.CameraState
import dev.iris.camera.ColorProfile
import dev.iris.camera.CreativePhase
import dev.iris.camera.CreativeStatus
import dev.iris.camera.LensCapabilities
import dev.iris.camera.LightPaintBlendMode
import dev.iris.camera.TimelapseProfile
import dev.iris.camera.VideoOption
import java.util.Locale

internal val CameraMode.creative get() = this == CameraMode.TIMELAPSE || this == CameraMode.LIGHT_PAINT

internal fun LensCapabilities.supportsMode(mode: CameraMode, gpu: Boolean) = when (mode) {
    CameraMode.PHOTO -> true
    CameraMode.VIDEO -> video.options.isNotEmpty()
    CameraMode.TIMELAPSE -> gpu && timelapseOptions.isNotEmpty()
    CameraMode.LIGHT_PAINT -> gpu && lightPaintSizes.isNotEmpty()
}

private val Text = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
private enum class Setting(val label: String) {
    INTERVAL("Interval"), FPS("Output fps"), PROFILE("Timelapse profile"), BITRATE("Timelapse bitrate")
}

private val TimelapseProfile.label get() = when (this) {
    TimelapseProfile.LOG_10BIT -> "10-bit Log"
    TimelapseProfile.REC_709 -> "Rec. 709"
}

internal fun String.toBitrate(range: IntRange): Int? {
    if (!matches(Regex("[0-9]{1,4}([.,][0-9]{1,6})?"))) return null
    val bits = replace(',', '.').toBigDecimal().movePointRight(6).toLong()
    return if (bits in range.first.toLong()..range.last.toLong()) bits.toInt() else null
}

@Composable
private fun BitratePicker(option: VideoOption, current: Int, choose: (Int) -> Unit) {
    val range = option.bitrateRange
    var value by remember(current) { mutableStateOf(current.mbps().substringBefore(' ')) }
    val parsed = value.toBitrate(range)
    BasicText("${range.first.mbps()} – ${range.last.mbps()}", Modifier.padding(horizontal = 10.dp),
        style = Text.copy(color = Color.LightGray))
    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicTextField(value, { if (it.length <= 11) value = it },
            Modifier.weight(1f).semantics { contentDescription = "Custom Mbps" }
                .border(1.dp, if (parsed != null) Color.Gray else Color.Red, RoundedCornerShape(8.dp)).padding(12.dp),
            textStyle = Text, singleLine = true, cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        Pill("Apply bitrate", "Apply", parsed != null, parsed != null) { parsed?.let(choose) }
    }
    option.bitratePresets.forEach { rate -> Choice(rate.mbps(), rate == current) { choose(rate) } }
}

@Composable
private fun TimelapseSettings(options: List<VideoOption>, settings: CreativeStatus, send: (CameraIntent) -> Unit) {
    val profile = settings.timelapseProfile
    val color = if (profile == TimelapseProfile.LOG_10BIT) ColorProfile.LOG else ColorProfile.REC_709
    val fps = settings.timelapseOutputFps
    val availableRates = options.filter { it.profile == color }.map { it.fps }.distinct().sorted()
    val profiles = options.map { if (it.profile == ColorProfile.LOG) TimelapseProfile.LOG_10BIT else TimelapseProfile.REC_709 }.distinct()
    val option = options.firstOrNull { it.profile == color && it.fps == fps }
    val interval = settings.timelapseIntervalMs
    val idle = !settings.busy
    var picker by remember(options, idle) { mutableStateOf<Setting?>(null) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Pill(Setting.INTERVAL.label, "${interval / 1000} s", idle) { picker = Setting.INTERVAL }
        Pill(Setting.FPS.label, "$fps fps", idle && availableRates.size > 1) { picker = Setting.FPS }
        Pill(Setting.PROFILE.label, profile.label, idle && profiles.size > 1,
            profile == TimelapseProfile.LOG_10BIT) { picker = Setting.PROFILE }
        if (option != null) Pill(Setting.BITRATE.label, settings.timelapseBitrate.mbps(),
            idle && option.bitrateRange.first < option.bitrateRange.last) { picker = Setting.BITRATE }
    }
    val setting = picker ?: return
    PickerDialog(setting.label, { picker = null }) {
        fun select(intent: CameraIntent.Creative) {
            picker = null
            send(intent)
        }
        when (setting) {
            Setting.INTERVAL -> CreativeStatus.intervals.forEach {
                Choice("${it / 1000} s", it == interval) { select(CameraIntent.SetTimelapseInterval(it)) }
            }
            Setting.FPS -> availableRates.forEach {
                Choice("$it fps", it == fps) { select(CameraIntent.SetTimelapseFps(it)) }
            }
            Setting.PROFILE -> profiles.forEach {
                Choice(it.label, it == profile) { select(CameraIntent.SetTimelapseProfile(it)) }
            }
            Setting.BITRATE -> if (option != null) BitratePicker(option, settings.timelapseBitrate) {
                select(CameraIntent.SetTimelapseBitrate(it))
            }
        }
    }
}

@Composable
private fun Action(label: String, description: String, enabled: Boolean, primary: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val fill = if (primary && enabled) Accent else Color(0xFF242424)
    val ink = if (!enabled) Color.Gray else if (primary) Color.Black else Color.White
    Box(Modifier.semantics { contentDescription = description }.clickable(enabled, role = Role.Button, onClick = onClick)
        .sizeIn(minWidth = 74.dp, minHeight = 52.dp), contentAlignment = Alignment.Center) {
        BasicText(label, Modifier.background(fill, shape).padding(horizontal = 18.dp, vertical = 11.dp),
            style = Text.copy(color = ink, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
internal fun CreativeControls(state: CameraState, send: (CameraIntent) -> Unit) {
    val lens = state.activeLens ?: return
    val settings = state.creative
    val phase = settings.phase
    val ready = state.phase == CameraPhase.STREAMING && state.message == null
    val timelapse = state.mode == CameraMode.TIMELAPSE
    if (timelapse) TimelapseSettings(lens.timelapseOptions, settings, send)
    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (blend in LightPaintBlendMode.entries) {
            val name = if (blend == LightPaintBlendMode.LIGHTEN) "Lighten" else "Additive"
            Pill(name, name, !settings.busy, blend == settings.lightPaintBlendMode) {
                send(CameraIntent.SetLightPaintBlend(blend))
            }
        }
    }
    val seconds = settings.elapsedMs / 1000L
    val clock = String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    val status = when (phase) {
        CreativePhase.LOCKING -> "Locking AE and WB…"
        CreativePhase.SAVING -> "Saving…"
        CreativePhase.PAUSED -> "Paused"
        else -> null
    }
    BasicText(listOfNotNull(status, "${settings.frames} frames", clock).joinToString("  ·  "),
        Modifier.padding(vertical = 6.dp), style = Text.copy(color = if (settings.busy) Accent else Color.LightGray,
            fontFamily = FontFamily.Monospace))
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val active = phase == CreativePhase.ACTIVE
        val paused = phase == CreativePhase.PAUSED
        if (timelapse) {
            if (settings.busy) Action("Stop", "Stop timelapse", active && settings.frames > 0, true) {
                send(CameraIntent.StopTimelapse)
            } else Action("Start", "Start timelapse", ready, true) { send(CameraIntent.StartTimelapse) }
        } else {
            if (active) Action("Pause", "Pause light painting", settings.frames > 0, false) {
                send(CameraIntent.PauseLightPaint)
            } else {
                val label = if (paused) "Resume" else "Start"
                Action(label, "$label light painting", paused || (!settings.busy && ready), !paused) {
                    send(CameraIntent.StartLightPaint)
                }
            }
            if (settings.busy) {
                Action("Save", "Save light painting", (active || paused) && settings.frames > 0, true) {
                    send(CameraIntent.StopAndSaveLightPaint)
                }
                Action("Reset", "Reset light painting", active || paused, false) { send(CameraIntent.ResetLightPaint) }
            }
        }
    }
}
