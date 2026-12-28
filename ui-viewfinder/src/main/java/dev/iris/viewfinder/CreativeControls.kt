package dev.iris.viewfinder

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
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
internal fun BitratePicker(option: VideoOption, current: Int, choose: (Int) -> Unit) {
    val range = option.bitrateRange
    var value by remember(current) { mutableStateOf(current.mbps().substringBefore(' ')) }
    val parsed = value.toBitrate(range)
    Text(
        "${range.first.mbps()} – ${range.last.mbps()}",
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodySmall.copy(color = IrisPalette.InkMuted),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = { if (it.length <= 11) value = it },
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = "Custom Mbps" }
                .border(1.dp, if (parsed != null) IrisPalette.BorderStrong else IrisPalette.Coral, HudSquircle)
                .padding(12.dp),
            textStyle = MaterialTheme.typography.bodySmall.copy(color = IrisPalette.Ink, fontSize = 13.sp),
            singleLine = true,
            cursorBrush = SolidColor(IrisPalette.Cyan),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        IrisActionButton("Apply", enabled = parsed != null, primary = true, description = "Apply bitrate") {
            parsed?.let(choose)
        }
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
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        IrisPillButton(Setting.INTERVAL.label, "${interval / 1000}S", idle, icon = IrisIcons.Timer, accent = IrisPalette.Violet) { picker = Setting.INTERVAL }
        IrisPillButton(Setting.FPS.label, "${fps}P", idle && availableRates.size > 1, accent = IrisPalette.Violet) { picker = Setting.FPS }
        IrisPillButton(Setting.PROFILE.label, profile.label, idle && profiles.size > 1, profile == TimelapseProfile.LOG_10BIT, accent = IrisPalette.Violet) {
            picker = Setting.PROFILE
        }
        if (option != null) {
            IrisPillButton(Setting.BITRATE.label, settings.timelapseBitrate.mbps(), idle && option.bitrateRange.first < option.bitrateRange.last, accent = IrisPalette.Violet) {
                picker = Setting.BITRATE
            }
        }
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
internal fun StartCreative(mode: CameraMode, ready: Boolean, send: (CameraIntent) -> Unit) {
    if (mode == CameraMode.TIMELAPSE) {
        IrisActionButton("Start", icon = IrisIcons.Play, enabled = ready, primary = true, accent = IrisPalette.Violet, description = "Start timelapse") {
            send(CameraIntent.StartTimelapse)
        }
    } else {
        IrisActionButton("Start", icon = IrisIcons.Play, enabled = ready, primary = true, accent = IrisPalette.Amber, description = "Start light painting") {
            send(CameraIntent.StartLightPaint)
        }
    }
}

@Composable
internal fun CreativeOptions(state: CameraState, send: (CameraIntent) -> Unit) {
    val lens = state.activeLens ?: return
    val settings = state.creative
    val timelapse = state.mode == CameraMode.TIMELAPSE
    if (timelapse) {
        TimelapseSettings(lens.timelapseOptions, settings, send)
    } else {
        IrisSegmentedTrack(Modifier.padding(top = 4.dp)) {
            for (blend in LightPaintBlendMode.entries) {
                val name = if (blend == LightPaintBlendMode.LIGHTEN) "Lighten" else "Additive"
                IrisSegmentItem(name, blend == settings.lightPaintBlendMode, enabled = !settings.busy, compact = true, accent = IrisPalette.Amber) {
                    send(CameraIntent.SetLightPaintBlend(blend))
                }
            }
        }
    }
}

@Composable
internal fun CreativeProgress(state: CameraState, send: (CameraIntent) -> Unit) {
    val settings = state.creative
    val phase = settings.phase
    val timelapse = state.mode == CameraMode.TIMELAPSE
    val accent = if (timelapse) IrisPalette.Violet else IrisPalette.Amber
    val seconds = settings.elapsedMs / 1000L
    val clock = String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    val status = when (phase) {
        CreativePhase.LOCKING -> "LOCKING AE/WB"
        CreativePhase.SAVING -> "SAVING"
        CreativePhase.PAUSED -> "PAUSED"
        else -> null
    }
    Text(
        text = listOfNotNull(status, "${settings.frames} F", clock).joinToString("  ·  "),
        modifier = Modifier.padding(vertical = 6.dp),
        style = MaterialTheme.typography.bodySmall.copy(
            color = if (settings.busy) accent else IrisPalette.InkMuted,
            fontWeight = FontWeight.Medium,
        ),
    )
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val active = phase == CreativePhase.ACTIVE
        val paused = phase == CreativePhase.PAUSED
        if (timelapse) {
            IrisActionButton("Stop", enabled = active && settings.frames > 0, primary = true, accent = IrisPalette.Coral, description = "Stop timelapse") {
                send(CameraIntent.StopTimelapse)
            }
        } else {
            if (active) IrisActionButton("Pause", enabled = settings.frames > 0, primary = false, description = "Pause light painting") {
                send(CameraIntent.PauseLightPaint)
            } else if (paused) IrisActionButton("Resume", primary = false, description = "Resume light painting") {
                send(CameraIntent.StartLightPaint)
            }
            IrisActionButton("Save", enabled = (active || paused) && settings.frames > 0, primary = true, accent = IrisPalette.Cyan, description = "Save light painting") {
                send(CameraIntent.StopAndSaveLightPaint)
            }
            IrisActionButton("Reset", enabled = active || paused, destructive = true, description = "Reset light painting") {
                send(CameraIntent.ResetLightPaint)
            }
        }
    }
}
