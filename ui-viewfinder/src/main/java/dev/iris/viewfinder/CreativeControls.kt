package dev.iris.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import kotlin.math.roundToInt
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
    CameraMode.PHOTO -> routes.isNotEmpty() // Preview-only lenses can return here without a shutter.
    CameraMode.VIDEO -> gpu && video.options.isNotEmpty()
    CameraMode.TIMELAPSE -> gpu && timelapseOptions.isNotEmpty()
    CameraMode.LIGHT_PAINT -> gpu && lightPaintSizes.isNotEmpty()
}

private enum class Setting(val label: String) {
    INTERVAL("Interval"), FPS("Output fps"), PROFILE("Timelapse profile"), BITRATE("Timelapse bitrate")
}

private val TimelapseProfile.label get() = when (this) {
    TimelapseProfile.LOG_10BIT -> "Flat Log (10-bit)"
    TimelapseProfile.REC_709 -> "Standard (Rec.709)"
}

internal fun String.toBitrate(range: IntRange): Int? {
    if (!matches(Regex("[0-9]{1,4}([.,][0-9]{1,6})?"))) return null
    val bits = replace(',', '.').toBigDecimal().movePointRight(6).toLong()
    return if (bits in range.first.toLong()..range.last.toLong()) bits.toInt() else null
}

/** Decimal bytes written by a video-only stream at this bitrate over one minute. */
internal fun Int.bytesPerMinute(): Long? = if (this <= 0) null else toLong() * 60 / 8

/** Human-readable encoder bitrate bound (avoids ugly `0.000001 Mbps` when OEM reports 1 bps). */
internal fun Int.bitrateBoundLabel(): String = if (this < 1_000_000) "< 1 Mbps" else mbps()

/** Convert a slider position in Mbps to an exact encoder-valid bitrate in bps. */
internal fun sliderToBitrate(mbps: Float, range: IntRange): Int {
    if (range.first >= range.last) return range.first
    val snapped = if (range.last - range.first >= 2_000_000) mbps.roundToInt() * 1_000_000L
        else (mbps * 1_000_000f).toLong()
    return snapped.coerceIn(range.first.toLong(), range.last.toLong()).toInt()
}

@Composable
internal fun BitratePicker(option: VideoOption, current: Int, choose: (Int) -> Unit) {
    val range = option.bitrateRange
    var value by remember(current) { mutableStateOf(current.mbps().substringBefore(' ')) }
    val parsed = value.toBitrate(range)
    val activeBps = (parsed ?: current).coerceIn(range)
    val minMbps = range.first / 1_000_000f
    val maxMbps = range.last / 1_000_000f
    val sliderMbps = activeBps / 1_000_000f
    val haptics = rememberTactileHaptics()
    val feedback = DialFeedback.current
    var lastTickMbps by remember { mutableStateOf(sliderMbps.roundToInt()) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Higher bitrate keeps more detail in motion, but makes larger files.",
            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(activeBps.mbps(), style = SheetTitle.copy(color = TextPrimary))
            activeBps.bytesPerMinute()?.fileSize()?.let { estimate ->
                Text(
                    "Video only · about $estimate / min",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary),
                )
            }
        }
        if (maxMbps > minMbps) {
            Slider(
                value = sliderMbps.coerceIn(minMbps, maxMbps),
                onValueChange = { next ->
                    val bps = sliderToBitrate(next, range)
                    val tick = bps / 1_000_000
                    if (tick != lastTickMbps) {
                        lastTickMbps = tick
                        haptics.tick(feedback)
                    }
                    value = bps.mbps().substringBefore(' ')
                },
                valueRange = minMbps..maxMbps,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Bitrate slider" },
                colors = SliderDefaults.colors(
                    thumbColor = AccentPrimary,
                    activeTrackColor = AccentPrimary,
                    inactiveTrackColor = Surface3,
                ),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(range.first.bitrateBoundLabel(), style = MicroBadge.copy(color = TextSecondary))
                Text(range.last.bitrateBoundLabel(), style = MicroBadge.copy(color = TextSecondary))
            }
        }
        if (option.bitratePresets.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                option.bitratePresets.forEach { rate ->
                    val shortLabel = rate.mbps().substringBefore(' ') + "M"
                    IrisSegmentItem(
                        label = shortLabel,
                        selected = rate == activeBps,
                        description = rate.mbps(),
                        compact = true,
                        minWidthDp = 50,
                        accent = AccentPrimary,
                    ) {
                        value = rate.mbps().substringBefore(' ')
                        lastTickMbps = rate / 1_000_000
                    }
                }
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = { value = it },
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = "Custom Mbps" }
                .heightIn(min = 48.dp).background(Surface2, ControlShape)
                .border(0.5.dp, if (parsed != null) BorderStrong else AccentRecord, ControlShape)
                .padding(12.dp),
            textStyle = MaterialTheme.typography.bodySmall.copy(color = TextPrimary, fontSize = 13.sp),
            singleLine = true,
            cursorBrush = SolidColor(AccentPrimary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        IrisActionButton("APPLY", enabled = parsed != null, primary = true, description = "Apply bitrate") {
            parsed?.let(choose)
        }
    }
    if (parsed == null) {
        Text("Enter a supported rate in Mbps with up to six decimal places.",
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall.copy(color = AccentRecord))
    }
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
        IrisPillButton(Setting.INTERVAL.label, "${interval / 1000}S", idle, icon = IrisIcons.Timer, accent = AccentPrimary) { picker = Setting.INTERVAL }
        IrisPillButton(Setting.FPS.label, "${fps}P", idle && availableRates.size > 1, accent = AccentPrimary) { picker = Setting.FPS }
        IrisPillButton(Setting.PROFILE.label, profile.label, idle && profiles.size > 1, profile == TimelapseProfile.LOG_10BIT, accent = AccentPrimary) {
            picker = Setting.PROFILE
        }
        if (option != null) {
            IrisPillButton(Setting.BITRATE.label, settings.timelapseBitrate.mbps(), idle && option.bitrateRange.first < option.bitrateRange.last, accent = AccentPrimary) {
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
    val lapse = mode == CameraMode.TIMELAPSE
    CaptureButton(if (lapse) "Start timelapse" else "Start light painting", ready) {
        send(if (lapse) CameraIntent.StartTimelapse else CameraIntent.StartLightPaint)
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
                IrisSegmentItem(name, blend == settings.lightPaintBlendMode, enabled = !settings.busy, compact = true, accent = AccentPrimary) {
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
    val accent = AccentPrimary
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
            color = if (settings.busy) accent else TextSecondary,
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
            IrisActionButton("Stop", enabled = active && settings.frames > 0, primary = true, accent = AccentRecord, description = "Stop timelapse") {
                send(CameraIntent.StopTimelapse)
            }
        } else {
            if (active) IrisActionButton("Pause", enabled = settings.frames > 0, primary = false, description = "Pause light painting") {
                send(CameraIntent.PauseLightPaint)
            } else if (paused) IrisActionButton("Resume", primary = false, description = "Resume light painting") {
                send(CameraIntent.StartLightPaint)
            }
            IrisActionButton("Save", enabled = (active || paused) && settings.frames > 0, primary = true, accent = AccentPrimary, description = "Save light painting") {
                send(CameraIntent.StopAndSaveLightPaint)
            }
            IrisActionButton("Reset", enabled = active || paused, destructive = true, description = "Reset light painting") {
                send(CameraIntent.ResetLightPaint)
            }
        }
    }
}
