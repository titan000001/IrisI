package dev.iris.viewfinder

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.iris.camera.AppSettings
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraState
import dev.iris.camera.CaptureMode
import dev.iris.camera.FrameGuide
import dev.iris.camera.MicSource
import dev.iris.camera.PeakingColor
import dev.iris.camera.PeakingSensitivity
import dev.iris.camera.PinnedShortcut
import dev.iris.camera.ScopeMode
import dev.iris.camera.VideoStabilizationMode
import dev.iris.camera.VolumeKeyMode
import java.util.Locale

@Composable
private fun SectionCard(index: String, title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).semantics { heading() },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(index, style = SectionLabel.copy(color = AccentPrimary))
            Text(
                title.uppercase(Locale.ROOT),
                style = SectionLabel.copy(color = TextSecondary),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .irisSurface(
                    fill = Surface1,
                    borderColor = BorderSubtle,
                    cornerRadius = 24.dp,
                    borderWidth = 0.5.dp,
                )
                .padding(horizontal = 14.dp, vertical = 6.dp),
            content = content,
        )
    }
}

@Composable
private fun SettingRow(
    label: String,
    action: Modifier,
    boundValue: Boolean = false,
    subtitle: String? = null,
    value: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }.then(action)
            .heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = label, style = BodyRow.copy(color = TextPrimary))
            if (subtitle != null) {
                Text(text = subtitle, style = ChipLabel.copy(color = TextSecondary))
            }
        }
        if (boundValue) Box(Modifier.weight(0.78f), contentAlignment = Alignment.CenterEnd) { value() }
        else value()
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, subtitle: String? = null, set: (Boolean) -> Unit) {
    SettingRow(label, Modifier.toggleable(value, role = Role.Switch, onValueChange = set), subtitle = subtitle) {
        BenchSwitch(checked = value)
    }
}

@Composable
internal fun <T> Select(
    label: String,
    value: T,
    options: List<T>,
    format: (T) -> String = { it.toString() },
    set: (T) -> Unit,
) {
    if (options.isEmpty()) return
    ValuePicker(label, format(value)) { close ->
        SessionChoices(options, value, false, format) { close(); set(it) }
    }
}

@Composable
internal fun ValuePicker(label: String, value: String, content: @Composable (() -> Unit) -> Unit) {
    PickerRow(label, value) { dismiss -> PickerDialog(label, dismiss) { content(dismiss) } }
}

@Composable
private fun PickerRow(label: String, value: String, dialog: @Composable (() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingRow(label, Modifier.clickable(role = Role.Button) { open = true }, boundValue = true) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = value,
                modifier = Modifier.weight(1f, fill = false),
                style = TelemetryMono.copy(color = TextPrimary),
            )
            Icon(IrisIcons.ChevronRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
        }
    }
    if (open) dialog { open = false }
}

@Composable
internal fun RowDivider() = Hairline(color = BorderSubtle.copy(alpha = 0.5f))

@Composable
internal fun SettingsSheet(state: CameraState, send: (CameraIntent) -> Unit, dismiss: () -> Unit) {
    val s = state.preferences
    fun save(next: AppSettings) = send(CameraIntent.SaveSettings(next))
    IrisUtilityPage("Settings", dismiss) {
        val lens = state.activeLens ?: return@IrisUtilityPage
        val caps = lens.video
        val video = caps.options
        val defaults = remember(s, caps, state.gpuAvailable) { if (state.gpuAvailable) s.videoFor(caps) else null }
        val stills = supportedCaptureModes(lens, state.capture.takeIf { state.mode == CameraMode.PHOTO })
        val startupModes = listOf(CameraMode.PHOTO, CameraMode.VIDEO).filter {
            if (it == CameraMode.PHOTO) stills.isNotEmpty() else defaults != null
        }
        val defaultStill = s.stillFor(stills)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f).navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        ) {
            item("section0") {
                listOfNotNull(state.settingsError, state.lookError).forEach { msg ->
                    Text(
                        msg,
                        Modifier.fillMaxWidth().padding(top = 8.dp)
                            .irisSurface(fill = AccentRecordContainer, borderColor = AccentRecord, cornerRadius = RadiusControl)
                            .padding(12.dp),
                        style = MaterialTheme.typography.bodySmall.copy(color = AccentRecord),
                    )
                }
                if ((defaultStill != null && defaultStill != s.still) || defaults?.let {
                        it.option.pipeline != s.pipeline || it.option.profile != s.profile || it.bitrate != s.bitrate ||
                            it.audio.source != s.mic || it.audio.sampleRate != s.rate || it.audio.bitrate != s.audioBitrate
                    } == true) {
                    Text("This lens uses the closest available settings. Your defaults are saved.",
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary))
                }
            }
            item("section1") {
                SectionCard("01", "Capture & storage") {
                    Text("Viewfinder changes last for one session. Timer and lens display choices carry over.",
                        Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    if (startupModes.isNotEmpty()) {
                        Select("Default capture mode", s.mode.takeIf { it in startupModes } ?: startupModes.first(), startupModes) {
                            save(s.copy(mode = it))
                        }
                        RowDivider()
                    }
                    if (defaultStill != null) {
                        Select("Default still format", defaultStill, stills, CaptureMode::label) { save(s.copy(still = it)) }
                        RowDivider()
                    }
                    if (stills.isNotEmpty()) {
                        ValuePicker("Default self-timer", timerLabel(s.selfTimerSec)) { close ->
                            TimerOptions(s.selfTimerSec, false) { close(); save(s.copy(selfTimerSec = it)) }
                        }
                    }
                    if (CaptureMode.CLEAN_JPEG in stills || lens.lightPaintSizes.isNotEmpty()) {
                        RowDivider()
                        PickerRow("JPEG quality", "${s.jpegQuality}%") { close ->
                            NumericDialSheet("JPEG quality", 85..100, s.jpegQuality, "%", close) {
                                save(s.copy(jpegQuality = it))
                            }
                        }
                    }
                    if (defaults != null) {
                        val option = defaults.option
                        val choices = video.filter { it.pipeline == option.pipeline }
                        RowDivider()
                        ValuePicker("Default video mode", option.pipeline.displayName(option.main10)) { close ->
                            PipelineChoices(video, option) { close(); save(s.copy(pipeline = it)) }
                        }
                        RowDivider()
                        ValuePicker("Default color look", option.profile.label()) { close ->
                            ProfileChoices(choices.map { it.profile }, option.profile) { close(); save(s.copy(profile = it)) }
                        }
                        RowDivider()
                        ValuePicker("Default video quality", defaults.bitrate.mbps()) { close ->
                            BitratePicker(option, defaults.bitrate) { close(); save(s.copy(bitrate = it)) }
                        }
                        if (lens.stabilizationModes.size > 1) {
                            RowDivider()
                            val stabOptions = VideoStabilizationMode.entries.filter { it in lens.stabilizationModes }
                            val currentStab = s.effectiveVideoStabilization.takeIf { it in stabOptions } ?: VideoStabilizationMode.OFF
                            Select("Video stabilization", currentStab, stabOptions, VideoStabilizationMode::label) {
                                save(s.copy(videoStabilization = it))
                            }
                        }
                    }
                }
            }
            item("section2") {
                SectionCard("02", "Controls & feedback") {
                    Toggle("Haptic dial feedback", s.haptics) { save(s.copy(haptics = it)) }
                    RowDivider()
                    Select("Volume buttons", s.effectiveVolumeKeyMode, VolumeKeyMode.entries, { it.label }) {
                        save(s.copy(volumeKeyMode = it, volumeShutter = it == VolumeKeyMode.SHUTTER))
                    }
                    RowDivider()
                    Toggle("Keep screen on in viewfinder", s.keepAwake) { save(s.copy(keepAwake = it)) }
                    if (lens.supportsAeLock) {
                        RowDivider()
                        Toggle("Lock exposure on record", s.lockAeOnRecord,
                            "Holds auto exposure steady once recording starts") { save(s.copy(lockAeOnRecord = it)) }
                    }
                    if (lens.supportsAfLock) {
                        RowDivider()
                        Toggle("Lock focus on record", s.lockAfOnRecord,
                            "Holds focus steady once recording starts") { save(s.copy(lockAfOnRecord = it)) }
                    }
                    if (lens.supportsAwbLock) {
                        RowDivider()
                        Toggle("Lock white balance on record", s.lockAwbOnRecord,
                            "Prevents color temperature shifts mid-take") { save(s.copy(lockAwbOnRecord = it)) }
                    }
                    RowDivider()
                    Select("Pinned HUD shortcut", s.effectivePinnedShortcut, PinnedShortcut.entries, PinnedShortcut::label) {
                        save(s.copy(pinnedShortcut = it))
                    }
                }
            }
            item("section3") {
                SectionCard("03", "Optics & overlays") {
                    if (state.map.lenses.size > 1) {
                        Toggle("Show all physical camera IDs", s.allLenses) { save(s.copy(allLenses = it)) }
                        RowDivider()
                    }
                    if (lens.rawPreviewSize != null && state.gpuAvailable) {
                        Toggle("Prefer RAW photo preview", s.preferRawPreview) { save(s.copy(preferRawPreview = it)) }
                        RowDivider()
                    }
                    if (state.gpuAvailable) {
                        PickerRow("Default zebra threshold", "${s.zebra} IRE") { close ->
                            NumericDialSheet("Default zebra threshold", 70..100, s.zebra, " IRE", close) {
                                save(s.copy(zebra = it))
                            }
                        }
                        RowDivider()
                        Select("Focus peaking color", s.effectivePeakingColor, PeakingColor.entries, PeakingColor::label) {
                            save(s.copy(peakingColor = it))
                        }
                        RowDivider()
                        Select("Focus peaking sensitivity", s.effectivePeakingSensitivity, PeakingSensitivity.entries, PeakingSensitivity::label) {
                            save(s.copy(peakingSensitivity = it))
                        }
                        RowDivider()
                        Toggle("Auto peaking while focusing", s.autoPeakingOnFocus,
                            "Turns on peaking only while adjusting MF") { save(s.copy(autoPeakingOnFocus = it)) }
                        RowDivider()
                        Toggle("Auto zebras on exposure", s.autoZebrasOnExposure,
                            "Shows highlight stripes while dialing ISO, shutter or EV") { save(s.copy(autoZebrasOnExposure = it)) }
                        RowDivider()
                        Select("Default scope mode", s.effectiveScopeMode, ScopeMode.entries, ScopeMode::label) {
                            save(s.copy(scopeMode = it))
                        }
                        RowDivider()
                    }
                    Select("Default frame guide", s.guide, FrameGuide.entries, FrameGuide::label) { save(s.copy(guide = it)) }
                    RowDivider()
                    Toggle("Start with expanded telemetry HUD", s.expanded) { save(s.copy(expanded = it)) }
                }
            }
            item("section4") {
                if (state.gpuAvailable) {
                    SectionCard("04", "LUT library") {
                        Toggle("Bake into JPEG and Rec.709 by default", s.bake) { save(s.copy(bake = it)) }
                        state.luts.forEach { lut ->
                            RowDivider()
                            SettingRow(lut.name, Modifier.clickable {
                                send(CameraIntent.SelectLut(lut.takeUnless { it == state.activeLut }))
                            }) {
                                if (state.activeLut == lut) {
                                    Text("ACTIVE", style = MaterialTheme.typography.labelSmall.copy(color = AccentPrimary))
                                }
                                if (lut.id.startsWith("asset:")) {
                                    Text("BUILT-IN", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary))
                                } else {
                                    var confirm by remember(lut) { mutableStateOf(false) }
                                    SheetAction("Remove", color = AccentRecord, icon = IrisIcons.Delete) { confirm = true }
                                    if (confirm) IrisModalBottomSheet("Remove ${lut.name}?", { confirm = false }) {
                                        IrisActionButton("Remove imported copy", IrisIcons.Delete, destructive = true) {
                                            confirm = false
                                            send(CameraIntent.RemoveLut(lut))
                                        }
                                    }
                                }
                            }
                        }
                        LutImportActions({ send(CameraIntent.PickLut) }, { send(CameraIntent.PickLuts) })
                    }
                }
            }
            item("section5") {
                if (defaults != null) {
                    val audio = caps.audio
                    SectionCard("05", "Audio") {
                        Select("Microphone mode", defaults.audio.source, audio.sources, MicSource::label) { save(s.copy(mic = it)) }
                        RowDivider()
                        PreferredInputSettings(audio, s, defaults.audio.sampleRate, ::save)
                        RowDivider()
                        Select("Audio quality", defaults.audio.bitrate, audio.bitrates.sorted(), Int::kbps) { save(s.copy(audioBitrate = it)) }
                    }
                }
            }
            item("section6") {
                var diagOpen by remember { mutableStateOf(false) }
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
                            style = TelemetryMono.copy(
                                color = if (lens.key == item.key) AccentPrimary else TextSecondary,
                            ),
                        )
                    }
                    RowDivider()
                    SettingRow("Check cameras & video speeds", Modifier.clickable(role = Role.Button) { diagOpen = true }) {
                        Icon(IrisIcons.ChevronRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
                if (diagOpen) IrisModalBottomSheet("Camera diagnostic (read-only)", { diagOpen = false }) {
                    Text(
                        "Discovered capabilities and hardware encoder routes. Saves nothing.",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary),
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    state.map.lenses.forEachIndexed { idx, item ->
                        if (idx > 0) RowDivider()
                        val id = item.physicalId ?: item.key
                        val codecs = item.video.options.map { it.codec.label }.distinct().joinToString("/").ifEmpty { "None" }
                        val maxOpt = item.video.options.maxByOrNull { it.size.width.toLong() * it.size.height * it.fps }
                        val topSpeed = maxOpt?.let { "${it.size.width}×${it.size.height} ${it.fps}p${if (it.openGate) " OG" else ""}" } ?: "No video"
                        val stab = item.stabilizationModes.joinToString("/") { it.name }
                        val locks = buildList {
                            if (item.supportsAeLock) add("AE")
                            if (item.supportsAfLock) add("AF")
                            if (item.supportsAwbLock) add("AWB")
                        }.joinToString("/").ifEmpty { "None" }
                        val rawInfo = if (item.rawSensorSupported) "RAW yes (${item.rawVideoSizes.maxByOrNull { it.width.toLong() * it.height }?.let { "${it.width}×${it.height}" } ?: "stills"})" else "RAW no"
                        Text(
                            "${item.facing} · ID $id\nTop: $topSpeed · Codecs: $codecs\n$rawInfo · Stab: $stab · Locks: $locks",
                            style = TelemetryMono.copy(color = TextPrimary),
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}
