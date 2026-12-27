package dev.iris.camera

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PresetTransitionTest {
    private val size = Dimensions(1440, 1080)
    private val wide = Dimensions(1280, 720)
    private val limits = ManualCapabilities(supportsManualSensor = true, isoRange = 100..3200,
        exposureTimeRangeNs = 10_000L..4_000_000_000L)
    private val direct = LensCapabilityMap.group(listOf(
        CameraInfo("main", true, listOf(size), manual = limits),
        CameraInfo("tele", true, listOf(wide), manual = limits),
    ))
    private val tele = direct.lenses.single { it.key == "tele" }
    private val option = VideoOption(wide, false, 30, ColorProfile.LOG, "test", "video/hevc",
        1..90_000_000, tele.routes.first(), main10 = true)
    private val video = VideoCapabilities(options = listOf(option), audio = AudioCapabilities(
        sources = listOf(MicSource.CAMCORDER), sampleRates = listOf(48_000), bitrates = listOf(192_000)))
    private val map = direct.copy(lenses = direct.lenses.map {
        if (it.key == tele.key) it.copy(video = video, timelapseOptions = listOf(option),
            lightPaintSizes = mapOf(option.route to wide)) else it
    })
    private val look = LookSettings(LutAsset("test", "Test", "test.cube"), true, true)
    private val monitors = MonitoringSettings(true, true, 85, true, true, FrameGuide.RATIO_4_3)
    private fun plan(mode: CameraMode) = ResolvedPreset(
        CameraPreset("p", "My Rig", mode = mode, captureMode = CaptureMode.RAW_BURST,
            burstLimit = 3, burstBracketEvStep = 2f, manual3A = ManualControls(50, 75_000_000L),
            monitoring = monitors, timelapseIntervalMs = 5_000, lightPaintBlendMode = LightPaintBlendMode.ADDITIVE),
        tele.key, video.resolve(null), look)
    private fun frame(id: String) = CameraTelemetry(id, null, null, null, null)

    @Test fun waitForOldOwnerThenInstallWholeSnapshotAndConsumeOnce() = runTest {
        val bridge = CaptureBridge()
        val log = mutableListOf<String>()
        val opened = mutableListOf<String>()
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { route, _, _, _, _, controls, report ->
                opened += route.cameraId
                try {
                    report(frame(route.cameraId))
                    awaitCancellation()
                } finally {
                    if (route.cameraId == "main") withContext(NonCancellable) {
                        delay(80)
                        assertEquals(ManualControls(), controls.value)
                        assertEquals(LookSettings(), bridge.looks)
                        assertEquals(MonitoringSettings(), bridge.monitoring)
                    }
                }
            }, { log.add(it) }, captures = bridge)
        engine.start()
        engine.attach("initial", size, 1)
        runCurrent()
        val target = plan(CameraMode.PHOTO)
        assertTrue(engine.applyPreset(target))
        assertFalse(engine.applyPreset(target))
        advanceTimeBy(40)
        assertEquals(listOf("main"), opened)
        advanceTimeBy(50)
        assertEquals(CameraPhase.WAITING_FOR_SURFACE, engine.state.value.phase)
        assertTrue(log.none { it.startsWith("Preset streaming") })
        engine.detach(1)
        engine.attach("replacement", wide, 2)
        runCurrent()
        assertEquals(listOf("main", "tele"), opened)
        val rig = engine.state.value
        assertEquals(CameraPhase.STREAMING, rig.phase)
        assertEquals("tele", rig.selectedKey)
        assertEquals(ManualControls(100, 75_000_000L), rig.controls)
        assertEquals(monitors, rig.monitoring)
        assertEquals(look, rig.looks)
        assertEquals(CaptureMode.RAW_BURST, rig.capture.mode)
        assertEquals(3, rig.burstLimit)
        assertEquals(2f, rig.burstBracketEvStep)
        assertEquals(target.video, engine.rememberedVideo)
        engine.control(CameraIntent.SetIso(500))
        engine.monitor(CameraIntent.SetHistogram(false))
        engine.attach("next", wide, 3)
        runCurrent()
        assertEquals(500, engine.state.value.controls.iso)
        assertFalse(engine.state.value.monitoring.showHistogram)
        assertEquals(1, log.count { it.startsWith("Preset streaming") })
    }

    @Test fun videoRespectsCadenceRejectsCompetingPresetAndIgnoresRetiredCallbacks() = runTest {
        lateinit var stale: VideoSession
        lateinit var callback: (CameraTelemetry) -> Unit
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { route, _, _, _, _, _, publish -> publish(frame(route.cameraId)); awaitCancellation() }, {},
            videoStream = { _, _, lens, _, controls, settings, session, report ->
                assertEquals(ManualControls(100, 1_000_000_000L / option.fps), controls.value)
                assertEquals(option, settings.option)
                stale = session
                callback = report
                session.update { it.copy(logAccepted = true) }
                report(frame(lens.key))
                awaitCancellation()
            })
        engine.start()
        engine.attach("main", size, 1)
        runCurrent()
        assertTrue(engine.applyPreset(plan(CameraMode.VIDEO)))
        engine.attach("tele", wide, 2)
        runCurrent()
        assertEquals(CameraMode.VIDEO, engine.state.value.mode)
        engine.video(CameraIntent.StartRecording)
        assertEquals(RecordingPhase.RECORDING, engine.state.value.video.phase)
        assertFalse(engine.applyPreset(plan(CameraMode.PHOTO)))
        engine.video(CameraIntent.StopRecording)
        assertFalse(engine.applyPreset(plan(CameraMode.PHOTO)))
        stale.update { it.copy(phase = RecordingPhase.IDLE) }
        assertTrue(engine.applyPreset(plan(CameraMode.PHOTO)))
        runCurrent()
        stale.update { it.copy(error = "retired session") }
        callback(frame("retired camera"))
        assertEquals(CameraMode.PHOTO, engine.state.value.mode)
        assertNull(engine.state.value.video.error)
        assertEquals("tele", engine.state.value.telemetry?.openedId)
    }

    @Test fun stillOrBurstInFlightAndInvalidTargetsCannotDisplacePreview() = runTest {
        val bridge = CaptureBridge()
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { route, _, _, _, _, _, publish -> publish(frame(route.cameraId)); awaitCancellation() }, {}, bridge)
        val target = plan(CameraMode.VIDEO)
        assertFalse(engine.applyPreset(target))
        engine.start()
        engine.attach("main", size, 1)
        runCurrent()
        bridge.publish(CaptureStatus(inFlight = true))
        assertFalse(engine.applyPreset(target))
        bridge.publish(CaptureStatus(bursting = true))
        assertFalse(engine.applyPreset(target))
        bridge.publish(CaptureStatus())
        assertFalse(engine.applyPreset(target.copy(lensKey = "missing")))
        assertFalse(engine.applyPreset(target.copy(video = null)))
        assertEquals(CameraPhase.STREAMING, engine.state.value.phase)
        assertEquals("main", engine.state.value.selectedKey)
    }

    @Test fun creativeOptionsAdmitRealFpsAndLockOutChangesDuringCapture() = runTest {
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { route, _, _, _, _, _, publish -> publish(frame(route.cameraId)); awaitCancellation() }, {},
            creativeStream = { _, _, _, _, route, _, session, report ->
                assertEquals(5_000L, session.settings.timelapseIntervalMs)
                assertEquals(LightPaintBlendMode.ADDITIVE, session.settings.lightPaintBlendMode)
                report(frame(route.cameraId))
                awaitCancellation()
            })
        engine.start()
        engine.attach("main", size, 1)
        runCurrent()
        assertTrue(engine.applyPreset(plan(CameraMode.LIGHT_PAINT)))
        engine.attach("tele", wide, 2)
        runCurrent()
        assertEquals(CameraMode.LIGHT_PAINT, engine.state.value.mode)
        assertTrue(engine.applyPreset(plan(CameraMode.TIMELAPSE)))
        runCurrent()
        assertEquals(option.fps, engine.state.value.creative.timelapseOutputFps)
        engine.creative(CameraIntent.StartTimelapse)
        assertEquals(CreativePhase.LOCKING, engine.state.value.creative.phase)
        assertFalse(engine.applyPreset(plan(CameraMode.PHOTO)))
    }
}
