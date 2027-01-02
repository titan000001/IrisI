package dev.iris.viewfinder

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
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
import dev.iris.camera.VideoCodec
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
    ColorProfile.REC_709 -> "Standard (Rec.709)"
    ColorProfile.HLG_10BIT -> "HDR (HLG 10-bit)"
    ColorProfile.LOG -> "Flat Log (S-Log3 10-bit)"
}

internal fun ColorProfile.explanation() = when (this) {
    ColorProfile.REC_709 -> "Ready to share anywhere. Natural color & contrast."
    ColorProfile.HLG_10BIT -> "Brighter highlights on HDR phones & TVs."
    ColorProfile.LOG -> "Flat image saved for color grading later."
}

internal fun VideoCodec.explanation() = when (this) {
    VideoCodec.HEVC -> "Smaller files · supports 10-bit Log & HDR."
    VideoCodec.H264 -> "Plays everywhere, including older editors."
    VideoCodec.AV1 -> "Smallest files on newer hardware."
}

internal fun MicSource.explanation() = when (this) {
    MicSource.CAMCORDER -> "Recommended for video. Focuses on what you film."
    MicSource.MIC -> "Balanced sound for voice and everyday clips."
    MicSource.UNPROCESSED -> "No noise cleanup or gain shaping. Best for editing."
}

private fun Int.fpsExplanation(profileNote: String?): String {
    val feel = when (this) {
        24 -> "Classic cinema look"
        25 -> "Broadcast standard (PAL)"
        30 -> "Smooth everyday video"
        48, 50 -> "Crisp motion"
        60 -> "Extra smooth · great for slow-mo"
        120 -> "Slow-motion capture"
        else -> null
    }
    return listOfNotNull(feel, profileNote).joinToString(" · ")
}

private fun Int.sampleRateExplanation() = when (this) {
    48_000 -> "Standard for video."
    44_100 -> "Matches music & CD audio."
    else -> null
}

private fun Int.audioBitrateExplanation() = when {
    this <= 128_000 -> "Smallest audio file"
    this <= 192_000 -> "Balanced quality (recommended)"
    this <= 256_000 -> "High quality"
    else -> "Highest quality"
}

private fun CameraMode.shortLabel() = when (this) {
    CameraMode.PHOTO -> "PHOTO"
    CameraMode.VIDEO -> "VIDEO"
    CameraMode.TIMELAPSE -> "LAPSE"
    CameraMode.LIGHT_PAINT -> "PAINT"
}

@Composable
internal fun ModeSwitcher(mode: CameraMode, choices: List<CameraMode>, send: (CameraIntent) -> Unit) {
    val slotWidth = 66.dp
    val activeIndex = choices.indexOf(mode).coerceAtLeast(0)
    val indicatorOffset by animateDpAsState(
        targetValue = slotWidth * activeIndex,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "modeIndicatorOffset",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .background(ScrimHud, CircleShape)
                .border(0.5.dp, BorderSubtle, CircleShape)
                .padding(3.dp),
        ) {
            // Sliding capsule indicator gliding between modes (MereFrame-inspired feel).
            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(slotWidth)
                    .height(48.dp)
                    .background(Surface3, CapsuleShape),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                for (choice in choices) {
                    val active = mode == choice
                    val labelColor by animateColorAsState(
                        targetValue = if (active) AccentPrimary else TextPrimary,
                        animationSpec = tween(200),
                        label = "modeLabelColor",
                    )
                    Box(
                        modifier = Modifier
                            .width(slotWidth)
                            .sizeIn(minHeight = 48.dp)
                            .clip(CapsuleShape)
                            .semantics(mergeDescendants = true) { contentDescription = choice.name }
                            .selectable(selected = active, role = Role.RadioButton) {
                                if (!active) send(CameraIntent.SetMode(choice))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = choice.shortLabel(),
                            maxLines = 1,
                            style = ChipLabel.copy(color = labelColor),
                        )
                    }
                }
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
    ColorProfile.REC_709 -> "Standard"
    ColorProfile.HLG_10BIT -> "HDR"
    ColorProfile.LOG -> when (logAccepted) {
        true -> "Log"
        false -> "Log!"
        null -> "Log…"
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
        IrisPillButton(
            Picker.SIZE.title,
            option.pillLabel(),
            idle && sizes.size > 1,
            highlight = option.openGate,
            accent = if (option.openGate) AccentManual else AccentPrimary,
            disabledReason = lockReason ?: "Only one resolution for this pipeline",
        ) { picker = Picker.SIZE }
        IrisPillButton(Picker.FPS.title, "${option.fps} fps", idle && rates.size > 1,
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
                    val note = rate.fpsExplanation(if ((option.profile to rate) !in combinations) "Changes look" else null)
                    Choice("$rate fps", rate == option.fps, note) { choose(CameraIntent.SetFrameRate(rate)) }
                }
                Picker.BITRATE -> BitratePicker(option, settings.bitrate) {
                    choose(CameraIntent.SetVideoBitrate(it))
                }
                Picker.PROFILE -> ProfileChoices(profiles, option.profile, note = {
                    val base = it.explanation()
                    if ((it to option.fps) !in combinations) "$base · Changes frame rate" else base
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

internal fun Dimensions.aspectTag(): String {
    val w = maxOf(width, height)
    val h = minOf(width, height)
    return when {
        h <= 0 -> "—"
        abs(w.toFloat() / h - 16f / 9f) < 0.03f -> "16:9"
        abs(w.toFloat() / h - 4f / 3f) < 0.03f -> "4:3"
        abs(w.toFloat() / h - 1f) < 0.03f -> "1:1"
        abs(w.toFloat() / h - 3f / 2f) < 0.03f -> "3:2"
        else -> {
            val r = w.toFloat() / h
            String.format(Locale.ROOT, "%.2f:1", r)
        }
    }
}

internal fun VideoOption.ratioKey(): String = when {
    openGate -> "Full"
    size.aspectTag() == "16:9" -> "16:9"
    size.aspectTag() == "4:3" -> "4:3"
    else -> "Other"
}

internal fun VideoOption.resolutionBadge(): String = when {
    size.width == 3840 && size.height == 2160 -> "4K"
    size.width == 1920 && size.height == 1080 -> "1080p"
    size.width == 1280 && size.height == 720 -> "720p"
    else -> "${minOf(size.width, size.height)}p"
}

internal fun Dimensions.shortTier(): String {
    val w = maxOf(width, height)
    val h = minOf(width, height)
    return when {
        w == 3840 && h == 2160 -> "4K"
        w == 1920 && h == 1080 -> "1080p"
        w == 1280 && h == 720 -> "720p"
        w >= 3840 -> "${(w / 1000.0).let { if (it % 1.0 == 0.0) it.toInt().toString() else String.format(Locale.ROOT, "%.1f", it) }}K"
        else -> "${width}×$height"
    }
}

internal fun VideoOption.pillLabel(): String = when {
    openGate -> "Full ${size.aspectTag()} · ${size.shortTier()}"
    size.shortTier().contains('×') -> size.label()
    else -> "${size.aspectTag()} · ${size.shortTier()}"
}

/** Percent of a reference sensor frame (e.g. 4:3 open gate) trimmed by this aspect ratio. */
internal fun Dimensions.aspectCropPercent(sensor: Dimensions): Int {
    val frameR = maxOf(width, height).toFloat() / maxOf(1, minOf(width, height))
    val sensorR = maxOf(sensor.width, sensor.height).toFloat() / maxOf(1, minOf(sensor.width, sensor.height))
    if (abs(frameR - sensorR) < 0.02f) return 0
    val kept = if (frameR > sensorR) sensorR / frameR else frameR / sensorR
    return ((1f - kept) * 100f).roundToInt().coerceIn(0, 90)
}

@Composable
private fun AspectRatioIcon(ratioKey: String, tint: Color) {
    Canvas(Modifier.size(22.dp, 16.dp)) {
        val stroke = Stroke(width = 1.5.dp.toPx())
        val (rw, rh) = when (ratioKey) {
            "16:9" -> size.width to size.width * 9f / 16f
            "4:3" -> size.height * 4f / 3f to size.height
            else -> size.width * 0.9f to size.height * 0.9f
        }
        val left = (size.width - rw) / 2f
        val top = (size.height - rh) / 2f
        if (ratioKey == "Full") {
            val len = 4.5.dp.toPx()
            val sw = 1.6.dp.toPx()
            drawLine(tint, Offset(left, top + len), Offset(left, top), sw)
            drawLine(tint, Offset(left, top), Offset(left + len, top), sw)
            drawLine(tint, Offset(left + rw - len, top), Offset(left + rw, top), sw)
            drawLine(tint, Offset(left + rw, top), Offset(left + rw, top + len), sw)
            drawLine(tint, Offset(left, top + rh - len), Offset(left, top + rh), sw)
            drawLine(tint, Offset(left, top + rh), Offset(left + len, top + rh), sw)
            drawLine(tint, Offset(left + rw - len, top + rh), Offset(left + rw, top + rh), sw)
            drawLine(tint, Offset(left + rw, top + rh - len), Offset(left + rw, top + rh), sw)
            drawRoundRect(
                color = tint.copy(alpha = 0.25f),
                topLeft = Offset(left + 2.dp.toPx(), top + 2.dp.toPx()),
                size = Size(rw - 4.dp.toPx(), rh - 4.dp.toPx()),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
        } else {
            drawRoundRect(
                color = tint,
                topLeft = Offset(left, top),
                size = Size(rw, rh),
                cornerRadius = CornerRadius(2.dp.toPx()),
                style = stroke,
            )
        }
    }
}

@Composable
private fun AspectFramePreview(selected: VideoOption, sensorRef: Dimensions) {
    val accent = if (selected.openGate) AccentManual else AccentPrimary
    val cropPct = selected.size.aspectCropPercent(sensorRef)
    val title = when {
        selected.openGate -> "Full sensor · Open Gate (${selected.size.aspectTag()})"
        selected.size.aspectTag() == "16:9" -> "16:9 Widescreen"
        selected.size.aspectTag() == "4:3" -> "4:3 Standard"
        else -> "${selected.size.aspectTag()} Aspect"
    }
    val subtitle = when {
        selected.openGate -> "0% cropped · crop later for Reels, YouTube or Cinema"
        cropPct == 0 -> "Matches the full sensor shape"
        else -> "Trims ~$cropPct% from top/bottom of the ${sensorRef.aspectTag()} sensor"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(RadiusControl))
            .background(Surface2)
            .border(0.5.dp, BorderSubtle, RoundedCornerShape(RadiusControl))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Canvas(Modifier.size(72.dp, 54.dp)) {
            val sensorAspect = maxOf(sensorRef.width, sensorRef.height).toFloat() / maxOf(1, minOf(sensorRef.width, sensorRef.height))
            val frameAspect = maxOf(selected.size.width, selected.size.height).toFloat() / maxOf(1, minOf(selected.size.width, selected.size.height))
            val maxW = size.width - 4.dp.toPx()
            val maxH = size.height - 4.dp.toPx()
            val (sw, sh) = if (maxW / maxH > sensorAspect) maxH * sensorAspect to maxH else maxW to maxW / sensorAspect
            val sl = (size.width - sw) / 2f
            val st = (size.height - sh) / 2f
            drawRoundRect(
                color = BorderStrong,
                topLeft = Offset(sl, st),
                size = Size(sw, sh),
                cornerRadius = CornerRadius(5.dp.toPx()),
                style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
            )
            val (fw, fh) = if (frameAspect >= sensorAspect) sw to (sw / frameAspect) else (sh * frameAspect) to sh
            val fl = (size.width - fw) / 2f
            val ft = (size.height - fh) / 2f
            drawRoundRect(
                color = accent.copy(alpha = 0.2f),
                topLeft = Offset(fl, ft),
                size = Size(fw, fh),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            drawRoundRect(
                color = accent,
                topLeft = Offset(fl, ft),
                size = Size(fw, fh),
                cornerRadius = CornerRadius(4.dp.toPx()),
                style = Stroke(width = 1.8.dp.toPx()),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = BodyRow.copy(color = TextPrimary, fontSize = 14.sp))
            Text(selected.size.label(), style = TelemetryMono.copy(color = accent))
            Text(subtitle, style = ChipLabel.copy(color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Normal))
        }
    }
}

@Composable
internal fun ResolutionChoices(sizes: List<VideoOption>, options: List<VideoOption>, current: VideoOption, choose: (Dimensions) -> Unit) {
    val ratioOrder = listOf("Full", "16:9", "4:3", "Other")
    val grouped = remember(sizes) { sizes.groupBy { it.ratioKey() } }
    val availableRatios = remember(grouped) { ratioOrder.filter { it in grouped } }
    var activeRatio by remember(current.size, current.openGate) { mutableStateOf(current.ratioKey()) }
    if (activeRatio !in availableRatios && availableRatios.isNotEmpty()) activeRatio = availableRatios.first()
    val sensorRef = remember(sizes) {
        sizes.firstOrNull { it.openGate }?.size
            ?: sizes.maxByOrNull { it.size.width.toLong() * it.size.height }?.size
            ?: current.size
    }
    val visibleItems = remember(grouped, activeRatio) {
        grouped[activeRatio].orEmpty().sortedByDescending { it.size.width.toLong() * it.size.height }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AspectFramePreview(current, sensorRef)

        if (availableRatios.size > 1) {
            IrisSegmentedTrack(Modifier.fillMaxWidth(), fill = Surface2) {
                availableRatios.forEach { key ->
                    val active = key == activeRatio
                    val accent = if (key == "Full") AccentManual else AccentPrimary
                    val fg = if (active) accent else TextPrimary
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .sizeIn(minHeight = 48.dp)
                            .clip(CapsuleShape)
                            .background(if (active) Surface3 else Color.Transparent, CapsuleShape)
                            .semantics(mergeDescendants = true) {
                                contentDescription = if (key == "Full") "Open Gate aspect ratio" else "$key aspect ratio"
                            }
                            .selectable(selected = active, role = Role.Tab) { activeRatio = key }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            AspectRatioIcon(key, fg)
                            Text(
                                text = if (key == "Full") "Open Gate" else key,
                                style = ChipLabel.copy(color = fg, fontSize = 11.sp),
                            )
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            visibleItems.forEach { item ->
                val (w, h) = item.size
                val isSelected = current.size == item.size
                val accent = if (item.openGate) AccentManual else AccentPrimary
                val badge = item.resolutionBadge()
                val title = when {
                    item.openGate -> "${minOf(w, h)}p Open Gate (${item.size.aspectTag()})"
                    w == 3840 && h == 2160 -> "4K UHD"
                    w == 1920 && h == 1080 -> "1080p Full HD"
                    w == 1280 && h == 720 -> "720p HD"
                    else -> "${item.size.aspectTag()} · ${item.size.shortTier()}"
                }
                val matching = options.filter { it.size == item.size && it.profile == current.profile }
                val note = when {
                    matching.isEmpty() -> "Changes color look"
                    matching.none { it.fps == current.fps } -> "Changes frame rate"
                    item.openGate -> "Whole sensor height & width · crop later for any app"
                    w == 3840 && h == 2160 -> "Sharpest widescreen detail"
                    w == 1920 && h == 1080 -> "Balanced sharpness, smaller files"
                    w == 1280 && h == 720 -> "Lightest files for long recordings"
                    else -> "Native ${item.size.aspectTag()} capture"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 48.dp)
                        .irisChoice(isSelected, accent = accent, radius = RadiusControl)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "$title, ${item.size.label()}"
                        }
                        .selectable(selected = isSelected, role = Role.RadioButton) { choose(item.size) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = 54.dp, minHeight = 34.dp)
                            .clip(CapsuleShape)
                            .background(if (isSelected) accent.copy(alpha = 0.2f) else Surface3)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(badge, maxLines = 1, style = MicroBadge.copy(color = if (isSelected) accent else TextPrimary))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = BodyRow.copy(color = if (isSelected) accent else TextPrimary, fontSize = 14.sp))
                        Text(note, style = ChipLabel.copy(color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Normal))
                    }
                    Text(item.size.label(), style = TelemetryMono.copy(color = if (isSelected) accent else TextSecondary))
                }
            }
        }
    }
}

@Composable
internal fun ProfileChoices(profiles: List<ColorProfile>, current: ColorProfile,
    note: (ColorProfile) -> String? = ColorProfile::explanation, choose: (ColorProfile) -> Unit) {
    listOf(ColorProfile.REC_709, ColorProfile.HLG_10BIT, ColorProfile.LOG).filter { it in profiles }.forEach { profile ->
        Choice(profile.label(), profile == current, note(profile)) { choose(profile) }
    }
}

internal fun VideoPipelineMode.displayName(tenBit: Boolean) = when (this) {
    VideoPipelineMode.CLEAN_GPU -> if (tenBit) "Standard 10-bit" else "Standard"
    VideoPipelineMode.RAW_ISP -> "RAW Sensor"
}

@Composable
internal fun PipelineChoices(options: List<VideoOption>, current: VideoOption, choose: (VideoPipelineMode) -> Unit) {
    for (mode in listOf(VideoPipelineMode.CLEAN_GPU, VideoPipelineMode.RAW_ISP)) {
        val available = options.filter { it.pipeline == mode }
        if (available.isEmpty()) continue
        val tenBit = if (current.pipeline == mode) current.main10 else available.any { it.main10 }
        val note = when {
            mode == VideoPipelineMode.RAW_ISP -> "Develops straight from sensor data. Best detail, more heat & power."
            tenBit -> "Uses the phone's 10-bit stream. Coolest & smoothest for long takes."
            else -> "Uses the phone's video stream. Coolest & smoothest for long takes."
        }
        Choice(mode.displayName(tenBit), current.pipeline == mode, note) { choose(mode) }
    }
}

internal fun MicSource.label() = when (this) {
    MicSource.CAMCORDER -> "Camcorder"
    MicSource.MIC -> "Standard mic"
    MicSource.UNPROCESSED -> "Raw mic"
}

@Composable
internal fun AudioPill(caps: AudioCapabilities, audio: AudioSettings, idle: Boolean, send: (CameraIntent) -> Unit,
    disabledReason: String? = null) {
    var expanded by remember(caps, idle) { mutableStateOf(false) }
    val rates = caps.ratesFor(audio.deviceId)
    val canEdit = caps.sources.isNotEmpty() && rates.isNotEmpty() && caps.bitrates.isNotEmpty()
    val rate = audio.sampleRate.khz().replace(".0 kHz", "kHz").replace(" kHz", "kHz")
    IrisPillButton("Audio", rate, idle && canEdit, highlight = expanded, icon = IrisIcons.Mic,
        disabledReason = if (!idle) disabledReason ?: "Stop recording to change audio"
        else if (!canEdit) "Audio controls unavailable on this lens" else null) { expanded = true }
    if (expanded) IrisModalBottomSheet("Audio", { expanded = false }) {
        Group("Microphone mode") {
            caps.sources.forEach { source ->
                Choice(source.label(), source == audio.source, source.explanation()) {
                    send(CameraIntent.SetMicSource(source))
                }
            }
        }
        if (caps.inputs.isNotEmpty()) Group("Which mic") {
            InputChoices(caps, audio.deviceId) { send(CameraIntent.SetAudioDevice(it?.id)) }
        }
        if (rates.isNotEmpty()) Group("Sample rate") {
            rates.sortedDescending().forEach { hz ->
                Choice(hz.khz(), hz == audio.sampleRate, hz.sampleRateExplanation()) {
                    send(CameraIntent.SetSampleRate(hz))
                }
            }
        }
        if (caps.bitrates.isNotEmpty()) Group("Audio quality") {
            caps.bitrates.sorted().forEach { bps ->
                Choice(bps.kbps(), bps == audio.bitrate, bps.audioBitrateExplanation()) {
                    send(CameraIntent.SetAudioBitrate(bps))
                }
            }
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

internal fun thermalLabel(status: Int?): String? = when (status) {
    null, 0, 1 -> null
    2 -> "THERMAL MOD"
    3 -> "THERMAL HIGH"
    else -> "THERMAL CRIT"
}

internal fun VideoStatus.readout(): String? = buildList {
    val live = gpu
    if (live != null) {
        add("Live ${live.pipeline.label(false)} · ${live.outputBits}-bit · ${live.output.label()} · ${live.dropped} dropped")
    } else settings?.option?.let { option ->
        add("Target ${option.pipeline.label(option.main10)} · ${option.size.label()}")
    }
    thermalLabel(thermalStatus)?.let { add("$it · Phone warming up; cadence may drop") }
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
