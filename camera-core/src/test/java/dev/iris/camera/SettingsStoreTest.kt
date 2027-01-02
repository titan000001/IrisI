package dev.iris.camera

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val value = AppSettings(CameraMode.VIDEO, CaptureMode.RAW_BURST, VideoPipelineMode.RAW_ISP,
        ColorProfile.LOG, 75_000_000, false, true, false, true, 72, FrameGuide.GRID_3X3, true, true,
        MicSource.MIC, 44_100, 256_000)

    @Test fun fullSnapshotSurvivesRestartAndFailedReplace() {
        SettingsStore(folder.root).save(value)
        val broken = SettingsStore(folder.root) { _, _ -> throw IOException("disk full") }
        assertThrows(IOException::class.java) { broken.save(AppSettings()) }
        assertEquals(value, SettingsStore(folder.root).load())
        assertEquals(listOf("settings.json"), folder.root.list()?.toList())
    }
    @Test fun preferredInputResolvesBeforeFirstStreamAndSurvivesUnavailableRoutes() {
        val stored = value.copy(preferredAudioInput = "Recorder #12")
        SettingsStore(folder.root).save(stored)
        val loaded = SettingsStore(folder.root).load()
        assertEquals(stored, loaded)
        val size = Dimensions(640, 480)
        val option = VideoOption(size, false, 30, ColorProfile.LOG, "codec", "hevc", 1..50_000_000,
            LensRoute.DirectOpen("lens", listOf(size), 90))
        val input = AudioInput(38, "Recorder #38", listOf(48_000))
        fun resolve(vararg inputs: AudioInput) = requireNotNull(loaded.videoFor(VideoCapabilities(listOf(option),
            audio = AudioCapabilities(inputs.toList(), listOf(MicSource.MIC), listOf(48_000, 44_100), listOf(256_000))))).audio
        assertEquals(AudioSettings(MicSource.MIC, 38, 48_000, 256_000), resolve(input))
        assertEquals(AudioSettings(MicSource.MIC, null, 44_100, 256_000), resolve())
        assertNull(resolve(input, input.copy(id = 39, name = "Recorder #39")).deviceId)
        assertNull(resolve(input.copy(sampleRates = emptyList())).deviceId)
        assertEquals(12, resolve(input, input.copy(id = 12, name = "Recorder #12")).deviceId)
        assertEquals(stored, SettingsStore(folder.root).load())
    }
    @Test fun corruptOrInvalidDocumentsAreQuarantined() {
        val file = File(folder.root, "settings.json")
        for (bad in listOf("{", "null", """{"mode":"unknown"}""", """{"zebra":101}""")) {
            file.writeText(bad)
            assertEquals(AppSettings(), SettingsStore(folder.root).load())
            assertTrue(folder.root.listFiles()!!.any { it.extension == "broken" && it.readText() == bad })
        }
    }
    @Test fun defaultsRespectLensAndAudioLimits() {
        val size = Dimensions(320, 240)
        val option = VideoOption(size, false, 30, ColorProfile.LOG, "codec", "hevc", 1..50_000_000,
            LensRoute.DirectOpen("lens", listOf(size), 90))
        val caps = VideoCapabilities(listOf(option), audio = AudioCapabilities(sources = listOf(MicSource.MIC),
            sampleRates = listOf(48_000), bitrates = listOf(256_000)))
        val resolved = requireNotNull(value.videoFor(caps))
        assertEquals(option, resolved.option)
        assertEquals(50_000_000, resolved.bitrate)
        assertEquals(AudioSettings(MicSource.MIC, null, 48_000, 256_000), resolved.audio)
        assertNull(value.videoFor(VideoCapabilities()))
    }
    @Test fun newEyeCamSettingsRoundTripAndLegacyDefaultsRemainSafe() {
        val updated = value.copy(selfTimerSec = 5, jpegQuality = 95, volumeKeyMode = VolumeKeyMode.EV,
            guide = FrameGuide.GRID_GOLDEN)
        SettingsStore(folder.root).save(updated)
        val loaded = SettingsStore(folder.root).load()
        assertEquals(updated, loaded)
        assertEquals(VolumeKeyMode.EV, loaded.effectiveVolumeKeyMode)

        File(folder.root, "settings.json").writeText("""{"mode":"PHOTO","volumeShutter":true,"bitrate":50000000,"zebra":95,"rate":48000,"audioBitrate":192000}""")
        val legacy = SettingsStore(folder.root).load()
        assertEquals(VolumeKeyMode.SHUTTER, legacy.effectiveVolumeKeyMode)
        assertEquals(0, legacy.selfTimerSec)
        assertEquals(PeakingColor.CYAN, legacy.effectivePeakingColor)
        assertEquals(PeakingSensitivity.MEDIUM, legacy.effectivePeakingSensitivity)
        assertEquals(VideoStabilizationMode.OFF, legacy.effectiveVideoStabilization)
        assertFalse(legacy.lockAeOnRecord)
        assertFalse(legacy.lockAfOnRecord)
        assertFalse(legacy.lockAwbOnRecord)
        assertFalse(legacy.autoPeakingOnFocus)
        assertFalse(legacy.autoZebrasOnExposure)
        assertTrue(legacy.effectiveFavoriteLutIds.isEmpty())

        val inspired = updated.copy(
            peakingColor = PeakingColor.YELLOW,
            peakingSensitivity = PeakingSensitivity.HIGH,
            autoPeakingOnFocus = true,
            autoZebrasOnExposure = true,
            lockAeOnRecord = true,
            lockAfOnRecord = true,
            lockAwbOnRecord = true,
            videoStabilization = VideoStabilizationMode.EIS,
            favoriteLutIds = setOf("classic-film", "custom-cube-1"),
        )
        SettingsStore(folder.root).save(inspired)
        assertEquals(inspired, SettingsStore(folder.root).load())
    }

    @Test fun adaptedDefaultsDoNotOverwriteTheSavedChoiceForOtherLenses() {
        val defaults = value.copy(still = CaptureMode.RAW_BURST)
        assertNull(defaults.stillFor(emptyList()))
        assertEquals(CaptureMode.CLEAN_JPEG, defaults.stillFor(listOf(CaptureMode.CLEAN_JPEG)))
        assertEquals(CaptureMode.RAW_BURST, defaults.stillFor(CaptureMode.entries))
        val size = Dimensions(320, 240)
        val option = VideoOption(size, true, 30, ColorProfile.REC_709, "encoder", "video/hevc",
            1..10_000_000, LensRoute.DirectOpen("lens", listOf(size), 90))
        val caps = VideoCapabilities(listOf(option), audio = AudioCapabilities(sources = listOf(MicSource.CAMCORDER),
            sampleRates = listOf(48_000), bitrates = listOf(192_000)))
        val active = requireNotNull(defaults.videoFor(caps))
        assertEquals(option, active.option)
        assertEquals(10_000_000, active.bitrate)
        assertEquals(AudioSettings(), active.audio)
        assertEquals(75_000_000, defaults.bitrate)
        assertEquals(ColorProfile.LOG, defaults.profile)
    }
}
