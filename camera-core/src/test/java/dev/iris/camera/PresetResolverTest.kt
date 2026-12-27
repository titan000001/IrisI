package dev.iris.camera

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class PresetResolverTest {
    @get:Rule val directory = TemporaryFolder()
    private val log = mutableListOf<String>()
    private val preview = Dimensions(1600, 1200)
    private val manual = ManualCapabilities(true, 100..3200, 500L..8_000_000_000L,
        minFocusDistance = 3f, aeCompensationRange = -4..4, aeCompensationStep = .5f,
        supportsManualFocus = true, supportsManualWb = true, supportsAeLock = true)
    private val direct = LensCapabilityMap.group(listOf(CameraInfo("wide", true, listOf(preview),
        orientation = 90, facing = Facing.BACK, focalLengthsMm = listOf(3f), manual = manual,
        rawSensorSupported = true, jpegSupported = true)))
    private val route = direct.lenses.single().routes.single()
    private val raw = VideoOption(preview, true, 30, ColorProfile.LOG, "encoder", "video/hevc",
        1_000_000..150_000_000, route, pipeline = VideoPipelineMode.RAW_ISP, main10 = true)
    private val clean = raw.copy(pipeline = VideoPipelineMode.CLEAN_GPU, bitrateRange = 2_000_000..70_000_000)
    private val mic = AudioCapabilities(sources = listOf(MicSource.MIC), sampleRates = listOf(44100),
        bitrates = listOf(128000))
    private val full = direct.lenses.single().copy(video = VideoCapabilities(listOf(clean, raw), audio = mic),
        lightPaintSizes = mapOf(route to preview), timelapseOptions = listOf(clean))
    private val lut = LutAsset("filmic", "Filmic", "asset.cube")
    private val monitors = MonitoringSettings(true, true, 95, true, true, FrameGuide.GRID_3X3)
    private fun state(lens: LensCapabilities = full) = CameraState(phase = CameraPhase.STREAMING,
        map = direct.copy(lenses = listOf(lens)), selectedKey = lens.key, activeLens = lens,
        looks = LookSettings(lut, true, true), luts = listOf(lut), gpuAvailable = true,
        monitoring = monitors, capture = CaptureStatus(CaptureMode.RAW_BURST, burstLimit = 3, burstBracketEvStep = 2f),
        controls = ManualControls(200, 4_000_000_000L, 1.25f, WhiteBalance(5000), -1,
            meteringPoint = MeteringPoint(1f, 1f, preview, 90)))
    private fun resolver(camera: CameraState = state()) = PresetResolver(camera, log::add)
    private val rig = CameraPreset("user", "Test", mode = CameraMode.VIDEO,
        preferredLensRole = LensRole(Facing.BACK, 1f, "old"), captureMode = CaptureMode.RAW_BURST,
        videoPipeline = VideoPipelineMode.RAW_ISP, videoProfile = ColorProfile.LOG,
        openGate = true, targetFps = 60, videoBitrateBps = 100_000_000,
        audioSettings = AudioSettings(MicSource.UNPROCESSED, 42, 96000, 320000),
        manual3A = ManualControls(50, 4_000_000_000L, 25f, WhiteBalance(11000), -6), evStepSize = 1f / 3,
        activeLutId = "missing", lutBakeIn = true, monitoring = monitors)

    @Test fun validatedStarterPresetsPreferRawButAllowCleanAndRejectUnavailableFeatures() {
        val presets = resolver().starters()
        assertEquals(listOf("RAW Open Gate Log", "RAW Burst AEB", "Light Painting"), presets.map { it.name })
        assertTrue(presets.all { it.isStarter && it.preferredLensRole.physicalKey == full.key })
        assertEquals(CameraMode.VIDEO, presets.first().mode)
        assertEquals(VideoPipelineMode.RAW_ISP, presets.first().videoPipeline)
        assertEquals(100_000_000, presets.first().videoBitrateBps)
        assertTrue(presets.first().openGate && presets.first().videoProfile == ColorProfile.LOG)
        assertEquals(CaptureMode.RAW_BURST, presets[1].captureMode)
        assertEquals(3, presets[1].burstLimit)
        assertEquals(2f, presets[1].burstBracketEvStep)
        assertEquals(CameraMode.LIGHT_PAINT, presets.last().mode)
        assertEquals(LightPaintBlendMode.LIGHTEN, presets.last().lightPaintBlendMode)
        val reduced = full.copy(video = full.video.copy(options = listOf(clean)), rawSensorSupported = false,
            lightPaintSizes = emptyMap())
        val fallback = resolver(state(reduced)).starters().single()
        assertEquals(VideoPipelineMode.CLEAN_GPU, fallback.videoPipeline)
        assertEquals(70_000_000, fallback.videoBitrateBps)
        assertTrue(resolver(state(reduced.copy(video = VideoCapabilities()))).starters().isEmpty())
    }

    @Test fun crossDeviceLimitsCadenceExposureAudioBitrateAndMissingLutTogether() {
        val reduced = full.copy(video = full.video.copy(options = listOf(clean)), rawSensorSupported = false)
        val target = resolver(state(reduced)).resolve(rig)
        assertEquals(full.key, target.lensKey)
        assertEquals(VideoSettings(clean, 70_000_000, AudioSettings(MicSource.MIC, null, 44100, 128000)), target.video)
        assertEquals(ManualControls(100, 1_000_000_000L / clean.fps, 3f, WhiteBalance(10000), -4), target.preset.manual3A)
        assertEquals(CaptureMode.CLEAN_JPEG, target.preset.captureMode)
        assertEquals(monitors, target.preset.monitoring)
        assertEquals(LookSettings(), target.looks)
        assertFalse(target.preset.lutBakeIn)
        val adapted = log.single()
        listOf("RAW_ISP", "CLEAN_GPU", "targetFps=60", "targetFps=30", "iso=50", "iso=100").forEach {
            assertTrue(adapted.contains(it))
        }
    }

    @Test fun snapshotRetainsInactiveVideoAndAllUserChoicesWithoutTapOrMeasuredState() {
        val state = state()
        val previous = VideoSettings(raw, 85_000_000, AudioSettings(MicSource.MIC, null, 44100, 128000))
        val saved = state.snapshotPreset("  Custom  ", previous)
        assertNull(saved.manual3A.meteringPoint)
        assertEquals("Custom", saved.name)
        assertEquals(state.controls.copy(meteringPoint = null), saved.manual3A)
        assertEquals(monitors, saved.monitoring)
        assertEquals(3, saved.burstLimit)
        assertEquals(2f, saved.burstBracketEvStep)
        assertEquals(raw.size, saved.videoSize)
        val restored = resolver().resolve(saved)
        assertEquals(previous, restored.video)
        assertEquals(state.looks, restored.looks)
        assertEquals(saved, restored.preset)
        assertTrue(log.isEmpty())
    }

    @Test fun unsupportedModeFallsBackToPhotoAndAutoOnlyLensDropsManualRequests() {
        val limited = full.copy(manual = ManualCapabilities(), rawSensorSupported = false,
            video = VideoCapabilities(), timelapseOptions = emptyList(), lightPaintSizes = emptyMap())
        val actual = resolver(state(limited).copy(gpuAvailable = false)).resolve(rig)
        assertEquals(CameraMode.PHOTO, actual.preset.mode)
        assertEquals(CaptureMode.CLEAN_JPEG, actual.preset.captureMode)
        assertEquals(ManualControls(), actual.preset.manual3A)
        assertFalse(actual.preset.monitoring.showHistogram)
        assertTrue(actual.preset.monitoring.showLeveler)
        assertNull(actual.video)
        assertThrows(IllegalArgumentException::class.java) { resolver(CameraState()).resolve(rig) }
    }

    @Test fun physicalRouteIntersectsParentLimitsAndPreservesEvAcrossStepSizes() {
        val child = full.copy(routes = listOf(LensRoute.LogicalPhysicalSurface("parent", listOf(preview), 90, full.key)))
        val parent = manual.copy(isoRange = 640..1600, exposureTimeRangeNs = 10_000L..4_000_000L)
        val camera = state(child).copy(map = LensCapabilityMap(listOf(child), capabilitiesById = mapOf("parent" to parent)))
        val actual = resolver(camera).resolve(rig.copy(mode = CameraMode.PHOTO))
        assertEquals(640, actual.preset.manual3A.iso)
        assertEquals(4_000_000L, actual.preset.manual3A.exposureTimeNs)
        assertEquals(-4, actual.preset.manual3A.evSteps)
        assertEquals(.5f, actual.preset.evStepSize)
    }

    @Test fun creativeCadenceIsAdmittedIndependentlyFromVideoAndAudio() {
        val camera = state(full.copy(video = VideoCapabilities()))
        val target = resolver(camera).resolve(rig.copy(mode = CameraMode.TIMELAPSE, timelapseIntervalMs = 2900,
            timelapseOutputFps = 24, timelapseBitrate = 100_000_000, timelapseProfile = TimelapseProfile.REC_709))
        assertEquals(CameraMode.TIMELAPSE, target.preset.mode)
        assertEquals(2000L, target.preset.timelapseIntervalMs)
        assertEquals(30, target.preset.timelapseOutputFps)
        assertEquals(70_000_000, target.preset.timelapseBitrate)
        assertEquals(TimelapseProfile.LOG_10BIT, target.preset.timelapseProfile)
        assertNull(target.video)
    }

    @Test fun serializedControllerWritesTapSnapshotAndReloadsItOnFreshDiscovery() = runTest {
        val initial = state()
        val camera = MutableStateFlow(initial)
        val applied = mutableListOf<ResolvedPreset>()
        fun controller() = PresetCoordinator(backgroundScope, camera, PresetStore(directory.root),
            { null }, applied::add, log::add)
        val first = controller()
        runCurrent()
        assertEquals(3, first.state.value.presets.size)
        first.accept(CameraIntent.SaveCurrentAsPreset("Night Test"))
        camera.value = initial.copy(controls = ManualControls(), looks = LookSettings(), monitoring = MonitoringSettings())
        runCurrent()
        val saved = first.state.value.presets.single { !it.isStarter }
        assertEquals(initial.controls.copy(meteringPoint = null), saved.manual3A)
        val fresh = controller()
        runCurrent()
        assertEquals(saved, fresh.state.value.presets.single { !it.isStarter })
        fresh.accept(CameraIntent.ApplyPreset(saved.id))
        fresh.accept(CameraIntent.ApplyPreset(saved.id))
        runCurrent()
        assertEquals(saved, applied.single().preset)
        fresh.accept(CameraIntent.RenamePreset(saved.id, "Updated"))
        runCurrent()
        assertEquals("Updated", fresh.state.value.presets.last().name)
        fresh.accept(CameraIntent.DeletePreset(saved.id))
        runCurrent()
        assertEquals(3, fresh.state.value.presets.size)
        assertNull(fresh.state.value.error)
        camera.value = initial.copy(capture = CaptureStatus(inFlight = true))
        fresh.accept(CameraIntent.SaveCurrentAsPreset("While Busy"))
        runCurrent()
        assertEquals(3, fresh.state.value.presets.size)
        assertEquals("Wait for the camera to be ready", fresh.state.value.error)
    }
}
