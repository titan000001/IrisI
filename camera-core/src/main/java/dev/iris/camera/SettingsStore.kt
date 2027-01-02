package dev.iris.camera

import com.google.gson.GsonBuilder
import com.google.gson.JsonParseException
import com.google.gson.Strictness
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

enum class VolumeKeyMode(val label: String) {
    SYSTEM("System"),
    SHUTTER("Shutter"),
    EV("Exposure"),
    FOCUS("AF Lock"),
}

data class AppSettings(
    val mode: CameraMode = CameraMode.PHOTO,
    val still: CaptureMode = CaptureMode.RAW_DNG,
    val pipeline: VideoPipelineMode = VideoPipelineMode.CLEAN_GPU,
    val profile: ColorProfile = ColorProfile.REC_709,
    val bitrate: Int = 50_000_000,
    val haptics: Boolean = true,
    val volumeShutter: Boolean = false,
    val keepAwake: Boolean = true,
    val allLenses: Boolean = false,
    val zebra: Int = 95,
    val guide: FrameGuide = FrameGuide.NONE,
    val expanded: Boolean = false,
    val bake: Boolean = false,
    val mic: MicSource = MicSource.CAMCORDER,
    val rate: Int = 48_000,
    val audioBitrate: Int = 192_000,
    val selfTimerSec: Int = 0,
    val jpegQuality: Int = 98,
    val volumeKeyMode: VolumeKeyMode? = null,
    val preferRawPreview: Boolean = true,
    val preferredAudioInput: String? = null,
    val peakingColor: PeakingColor? = null,
    val peakingSensitivity: PeakingSensitivity? = null,
    val autoPeakingOnFocus: Boolean = false,
    val autoZebrasOnExposure: Boolean = false,
    val lockAeOnRecord: Boolean = false,
    val lockAfOnRecord: Boolean = false,
    val lockAwbOnRecord: Boolean = false,
    val videoStabilization: VideoStabilizationMode? = null,
    val scopeMode: ScopeMode? = null,
    val pinnedShortcut: PinnedShortcut? = null,
    val favoriteLutIds: Set<String>? = null,
) {
    val effectiveVolumeKeyMode: VolumeKeyMode
        get() = volumeKeyMode ?: if (volumeShutter) VolumeKeyMode.SHUTTER else VolumeKeyMode.SYSTEM
    val effectivePeakingColor: PeakingColor
        get() = peakingColor ?: PeakingColor.CYAN
    val effectivePeakingSensitivity: PeakingSensitivity
        get() = peakingSensitivity ?: PeakingSensitivity.MEDIUM
    val effectiveVideoStabilization: VideoStabilizationMode
        get() = videoStabilization ?: VideoStabilizationMode.OFF
    val effectiveScopeMode: ScopeMode
        get() = scopeMode ?: ScopeMode.HISTOGRAM
    val effectivePinnedShortcut: PinnedShortcut
        get() = pinnedShortcut ?: PinnedShortcut.NONE
    val effectiveFavoriteLutIds: Set<String>
        get() = favoriteLutIds.orEmpty()

    internal fun valid() = mode in listOf(CameraMode.PHOTO, CameraMode.VIDEO) && still in CaptureMode.entries &&
        pipeline in VideoPipelineMode.entries && profile in ColorProfile.entries && bitrate > 0 &&
        zebra in 70..100 && guide in FrameGuide.entries && mic in MicSource.entries &&
        rate in listOf(44_100, 48_000) && audioBitrate in 128_000..320_000 &&
        selfTimerSec in listOf(0, 2, 5, 10) && jpegQuality in 85..100 &&
        (peakingColor == null || peakingColor in PeakingColor.entries) &&
        (peakingSensitivity == null || peakingSensitivity in PeakingSensitivity.entries) &&
        (videoStabilization == null || videoStabilization in VideoStabilizationMode.entries) &&
        (scopeMode == null || scopeMode in ScopeMode.entries) &&
        (pinnedShortcut == null || pinnedShortcut in PinnedShortcut.entries)

    /** Resolve defaults for this lens without overwriting preferences for other lenses. */
    fun videoFor(caps: VideoCapabilities): VideoSettings? {
        val available = caps.options.filter { it.pipeline == pipeline }.ifEmpty { caps.options }
        val matching = available.filter { it.profile == profile }.ifEmpty { available }
        val base = caps.copy(options = matching).resolve(null) ?: return null
        val input = caps.audio.preferredInput(preferredAudioInput)
        return caps.resolve(base.copy(bitrate = bitrate, audio = AudioSettings(mic, input?.id, rate, audioBitrate)))
    }

    fun stillFor(available: Collection<CaptureMode>): CaptureMode? =
        still.takeIf { it in available } ?: CaptureMode.entries.firstOrNull { it in available }
}

/** Sync the complete JSON before renaming it on the same volume. A failed write leaves the old file intact. */
internal class SettingsStore(private val directory: File, private val replace: (File, File) -> Unit = { src, dst ->
    Files.move(src.toPath(), dst.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
}) {
    private val file = File(directory, "settings.json")
    private val json = GsonBuilder().setStrictness(Strictness.STRICT).create()

    fun load(): AppSettings = synchronized(lock) {
        if (!file.exists()) return AppSettings()
        val text = file.readText()
        val parsed = try { json.fromJson(text, AppSettings::class.java) } catch (_: JsonParseException) { null }
        if (parsed != null && parsed.valid()) return parsed
        Files.move(file.toPath(), File(directory, "settings-${UUID.randomUUID()}.broken").toPath())
        AppSettings().also(::save)
    }

    fun save(settings: AppSettings) = synchronized(lock) {
        require(settings.valid())
        val temp = File.createTempFile("settings", ".tmp", directory)
        try {
            FileOutputStream(temp).use {
                it.write(json.toJson(settings).toByteArray())
                it.fd.sync()
            }
            replace(temp, file)
        } finally {
            temp.delete()
        }
    }

    private companion object { val lock = Any() }
}
