package dev.iris.camera

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class VideoSelectionTest {
    private val wide = Dimensions(1600, 900)
    private val native = Dimensions(2000, 1500)
    private val route = LensRoute.DirectOpen("standalone", listOf(native, wide), 90)
    private val base = VideoOption(wide, false, 30, ColorProfile.REC_709, "test", "video/hevc",
        10_000_000..210_000_000, route)
    private val audio = AudioCapabilities(
        listOf(AudioInput(17, "external", listOf(44_100))),
        listOf(MicSource.MIC, MicSource.CAMCORDER), listOf(48_000, 44_100),
        listOf(128_000, 192_000, 256_000),
    )
    private val caps = VideoCapabilities(listOf(
        base, base.copy(profile = ColorProfile.HLG_10BIT), base.copy(fps = 60),
        base.copy(size = native, openGate = true, bitrateRange = 1..40_000_000),
    ), audio = audio)

    @Test fun pipelineIsExplicitAndPreviewRetriesNeverCrossIt() {
        val raw = base.copy(pipeline = VideoPipelineMode.RAW_ISP, inputSize = native)
        val both = caps.copy(options = listOf(raw) + caps.options)
        val start = both.resolve(null)!!
        assertEquals(base, start.option)
        val selected = both.resolve(start, CameraIntent.SetPipeline(raw.pipeline))!!
        assertEquals(raw, selected.option)
        assertTrue(selected.previewPlans(both).all { it.first == raw })
        assertEquals(base, caps.resolve(selected)!!.option)
    }

    @Test fun bakingIsOptInAndRestrictedToDisplayReferredOutput() {
        val look = LookSettings(LutAsset("test", "Test", "test.cube"))
        assertFalse(look.bakeFor(ColorProfile.REC_709))
        assertEquals(listOf(ColorProfile.REC_709), ColorProfile.entries.filter(look.copy(lutBakeIn = true)::bakeFor))
    }

    @Test fun aMatchingPlanAloneCannotConfirmTheOutputGrade() {
        val log = base.copy(profile = ColorProfile.LOG, main10 = true)
        val request = GpuTelemetry(log.pipeline, wide, wide, 0, 0, 1f, 10, log.profile, false)
        assertFalse(request.matchesOutput(log))
        val verified = request.copy(gradeVerified = true)
        assertTrue(verified.matchesOutput(log))
        assertFalse(verified.copy(outputBits = 8).matchesOutput(log))
        assertFalse(verified.copy(output = native).matchesOutput(log))
        assertFalse(verified.copy(profile = ColorProfile.REC_709).matchesOutput(log))
    }

    @Test fun selectionUsesAdmittedCombinationsAndReclampsBitrate() {
        val start = caps.resolve(null)!!
        assertEquals(base, start.option)
        val fast = caps.resolve(start, CameraIntent.SetFrameRate(60))!!
        assertEquals(60, fast.option.fps)
        val hdr = caps.resolve(fast, CameraIntent.SetProfile(ColorProfile.HLG_10BIT))!!
        assertEquals(30, hdr.option.fps)
        assertEquals(ColorProfile.HLG_10BIT, hdr.option.profile)
        val high = caps.resolve(hdr, CameraIntent.SetVideoBitrate(Int.MAX_VALUE))!!
        assertEquals(210_000_000, high.bitrate)
        val gate = caps.resolve(high, CameraIntent.SetVideoSize(native))!!
        assertTrue(gate.option.openGate)
        assertEquals(ColorProfile.REC_709, gate.option.profile)
        assertEquals(40_000_000, gate.bitrate)
        assertNull(VideoCapabilities().resolve(start))
    }

    @Test fun explicitInputOnlyOffersCompatibleRatesAndCanReturnToAutomatic() {
        val mic = caps.resolve(null, CameraIntent.SetMicSource(MicSource.MIC))!!
        val external = caps.resolve(mic, CameraIntent.SetAudioDevice(17))!!
        assertEquals(44_100, external.audio.sampleRate)
        assertEquals(17, external.audio.deviceId)
        val auto = caps.resolve(external, CameraIntent.SetAudioDevice(null))!!
        assertNull(auto.audio.deviceId)
        assertEquals(MicSource.MIC, auto.audio.source)
        assertEquals(256_000, caps.resolve(auto, CameraIntent.SetAudioBitrate(256_000))!!.audio.bitrate)
    }

    @Test fun onlyEquivalentVideoRoutesCanReplaceAPreview() {
        val physical = LensRoute.LogicalPhysicalSurface("logical", listOf(wide), 90, "child")
        val alternate = base.copy(route = physical, previewSizes = physical.sizes)
        val options = caps.copy(options = caps.options + alternate)
        val plans = options.resolve(null)!!.previewPlans(options)
        assertEquals(base to wide, plans.first())
        assertEquals(alternate to wide, plans[1])
        assertTrue(plans.all { it.first.size == wide && it.first.fps == 30 && it.first.profile == base.profile })
    }

    @Test fun constraintsMustBeCompatibleInBothDirectionsAndKnown() {
        val mixed = mapOf(7L to setOf(7L), 8L to emptySet())
        assertFalse(mixed.allowsPair(7, 8))
        assertFalse(mixed.allowsPair(8, 7))
        assertFalse(mixed.allowsPair(7, 9))
        assertTrue(mixed.allowsPair(7, 7))
        assertTrue(mixed.allowsPair(8, 8))
        assertTrue(supportsCadence(33_337_750, 30))
        assertFalse(supportsCadence(33_337_750, 60))
    }

    @Test fun hlgRequiresTheRightSensorPathAndNeverRetriesAnSdrCameraStream() {
        assertTrue(allowsHlg(VideoPipelineMode.CLEAN_GPU, lensHlg = true, cameraHlg = true))
        assertFalse(allowsHlg(VideoPipelineMode.CLEAN_GPU, lensHlg = true, cameraHlg = false))
        assertFalse(allowsHlg(VideoPipelineMode.CLEAN_GPU, lensHlg = false, cameraHlg = true))
        assertTrue(allowsHlg(VideoPipelineMode.RAW_ISP, lensHlg = true, cameraHlg = false))
        assertFalse(allowsHlg(VideoPipelineMode.RAW_ISP, lensHlg = false, cameraHlg = true))
        val hlg = base.copy(main10 = true, profile = ColorProfile.HLG_10BIT, hlgInput = true)
        val fallbacks = caps.copy(options = listOf(hlg, hlg.copy(hlgInput = false)))
        val settings = VideoSettings(hlg, 20_000_000, AudioSettings())
        assertEquals(listOf(hlg), settings.previewPlans(fallbacks).map { it.first }.distinct())
        assertEquals(listOf(ColorProfile.REC_709), EncodedVideoProbe.allowedProfiles(false))
        assertEquals(ColorProfile.entries, EncodedVideoProbe.allowedProfiles(true))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun modeSwitchKeepsPhotoStreamIsolatedAndLocksVideoSettingsForTake() = runTest {
        val map = LensCapabilityMap.group(listOf(CameraInfo(route.cameraId, true, listOf(wide))))
        val lens = map.lenses.single().copy(video = caps)
        var photos = 0
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map.copy(lenses = listOf(lens)) },
            { _, _, _, _, _, _, report ->
                photos++
                report(CameraTelemetry(route.cameraId, null, null, null, null))
                awaitCancellation()
            }, {}, videoStream = { _, _, _, _, _, _, _, report ->
                report(CameraTelemetry(route.cameraId, null, null, null, null))
                awaitCancellation()
            })
        engine.start()
        engine.attach("surface", wide, 1)
        runCurrent()
        assertEquals(1, photos)
        engine.video(CameraIntent.SetMode(CameraMode.VIDEO))
        runCurrent()
        assertEquals(CameraMode.VIDEO, engine.state.value.mode)
        engine.video(CameraIntent.StartRecording)
        engine.video(CameraIntent.SetMode(CameraMode.PHOTO))
        engine.video(CameraIntent.SetFrameRate(60))
        runCurrent()
        assertEquals(RecordingPhase.RECORDING, engine.state.value.video.phase)
        assertEquals(30, engine.state.value.video.settings?.option?.fps)
        engine.video(CameraIntent.StopRecording)
        assertEquals(RecordingPhase.STOPPING, engine.state.value.video.phase)
        engine.stop()
        runCurrent()
        assertEquals(CameraPhase.STOPPED, engine.state.value.phase)
    }
}
