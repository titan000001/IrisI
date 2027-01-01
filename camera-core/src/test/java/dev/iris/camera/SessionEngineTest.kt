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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionEngineTest {
    private val size = Dimensions(1280, 720)
    private val direct = LensCapabilityMap.group(listOf("wide", "tele", "front").map {
        CameraInfo(it, openable = true, sizes = listOf(size))
    })

    private fun frame(id: String) = CameraTelemetry(id, null, null, null, null)

    @Test fun retiringOwnerRejectsControlAndRecordCommandsEvenBeforeCloseStarts() = runTest {
        val audio = AudioCapabilities(sources = listOf(MicSource.MIC), sampleRates = listOf(48_000),
            bitrates = listOf(192_000))
        val map = direct.copy(lenses = direct.lenses.map { lens ->
            val option = VideoOption(size, false, 30, ColorProfile.REC_709, "codec", "video/hevc",
                1..50_000_000, lens.routes.first())
            lens.copy(video = VideoCapabilities(listOf(option), audio = audio), manual = manual)
        })
        lateinit var owner: VideoSession
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { _, _, _, _, _, _, _ -> awaitCancellation() }, {},
            videoStream = { _, _, lens, _, _, _, session, report ->
                owner = session
                report(frame(lens.key))
                awaitCancellation()
            })
        engine.start()
        engine.attach("preview", size, 1)
        engine.video(CameraIntent.SetMode(CameraMode.VIDEO))
        runCurrent()
        engine.select("tele")
        engine.control(CameraIntent.SetIso(400))
        engine.video(CameraIntent.StartRecording)
        assertTrue(!owner.requested)
        runCurrent()
        assertEquals("tele", engine.state.value.selectedKey)
        assertNull(engine.state.value.controls.iso)
        engine.video(CameraIntent.StartRecording)
        assertTrue(owner.requested)
    }

    @Test fun creativeChoicesSurvivePauseAndDisconnectedCreativeLensFallsBackToPhoto() = runTest {
        val lens = direct.lenses.first()
        var map = direct.copy(lenses = listOf(lens.copy(lightPaintSizes = mapOf(lens.routes.first() to size))))
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { route, _, _, _, _, _, report -> report(frame(route.cameraId)); awaitCancellation() }, {},
            creativeStream = { _, _, _, _, route, _, _, report -> report(frame(route.cameraId)); awaitCancellation() })
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        engine.video(CameraIntent.SetMode(CameraMode.LIGHT_PAINT))
        runCurrent()
        engine.creative(CameraIntent.SetLightPaintBlend(LightPaintBlendMode.ADDITIVE))
        runCurrent()
        engine.stop()
        runCurrent()
        engine.start()
        runCurrent()
        assertEquals(LightPaintBlendMode.ADDITIVE, engine.state.value.creative.lightPaintBlendMode)
        engine.stop()
        runCurrent()
        map = direct.copy(lenses = direct.lenses.drop(1))
        engine.start()
        runCurrent()
        assertEquals(CameraMode.PHOTO, engine.state.value.mode)
        assertEquals(CameraPhase.STREAMING, engine.state.value.phase)
    }

    @Test fun monitoringSurvivesLensSwitchesAndDoesNotReopenCamera() = runTest {
        var opened = 0
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { direct }, { route, _, _, _, _, _, report ->
            opened++
            report(frame(route.cameraId))
            awaitCancellation()
        }, {})
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        engine.monitor(CameraIntent.SetZebraThreshold(111))
        assertEquals(100, engine.state.value.monitoring.zebraThresholdIre)
        engine.monitor(CameraIntent.SetZebraThreshold(0))
        engine.monitor(CameraIntent.SetHistogram(true))
        engine.monitor(CameraIntent.SetFocusPeaking(true))
        engine.monitor(CameraIntent.SetPeakingColor(PeakingColor.YELLOW))
        engine.monitor(CameraIntent.SetPeakingSensitivity(PeakingSensitivity.HIGH))
        engine.monitor(CameraIntent.SetFrameGuide(FrameGuide.GRID_3X3))
        runCurrent()
        assertEquals(1, opened)
        engine.select("tele")
        runCurrent()
        assertEquals(2, opened)
        assertEquals(MonitoringSettings(true, false, 70, true, false, FrameGuide.GRID_3X3,
            PeakingColor.YELLOW, PeakingSensitivity.HIGH),
            engine.state.value.monitoring)
        engine.video(CameraIntent.SetMode(CameraMode.LIGHT_PAINT))
        runCurrent()
        assertEquals(CameraMode.PHOTO, engine.state.value.mode)
    }

    @Test fun timelapseLocksTheOwnerAndAdmitsOnlyAdvertisedSettings() = runTest {
        val lens = direct.lenses.first()
        val option = VideoOption(size, false, 30, ColorProfile.LOG, "encoder", "video/hevc",
            1..20_000_000, lens.routes.first(), main10 = true)
        val map = direct.copy(lenses = direct.lenses.map {
            it.copy(timelapseOptions = listOf(option.copy(route = it.routes.first())))
        })
        val received = mutableListOf<CameraIntent.Creative>()
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { _, _, _, _, _, _, _ -> awaitCancellation() }, {},
            creativeStream = { _, _, _, _, route, take, session, report ->
                assertEquals(30, take?.fps)
                report(frame(route.cameraId))
                for (cmd in session.commands) {
                    received += cmd
                    session.update { it.copy(phase = CreativePhase.ACTIVE) }
                }
            })
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        engine.video(CameraIntent.SetMode(CameraMode.TIMELAPSE))
        runCurrent()
        engine.creative(CameraIntent.SetTimelapseInterval(2000L))
        runCurrent()
        engine.creative(CameraIntent.SetTimelapseInterval(999L))
        engine.creative(CameraIntent.StartTimelapse)
        engine.creative(CameraIntent.StartTimelapse)
        engine.video(CameraIntent.SetMode(CameraMode.PHOTO))
        engine.select("tele")
        runCurrent()
        assertEquals(lens.key, engine.state.value.selectedKey)
        assertEquals(CameraMode.TIMELAPSE, engine.state.value.mode)
        assertEquals(20_000_000, engine.state.value.creative.timelapseBitrate)
        assertEquals(2000L, engine.state.value.creative.timelapseIntervalMs)
        assertEquals(listOf(CameraIntent.StartTimelapse), received)
        engine.stop()
        runCurrent()
        assertEquals(CameraPhase.STOPPED, engine.state.value.phase)
    }

    @Test fun editingVideoUsesTheCurrentLensInsteadOfRevivingAnOldFrameRate() = runTest {
        val audio = AudioCapabilities(sources = listOf(MicSource.MIC), sampleRates = listOf(48_000), bitrates = listOf(192_000))
        val other = Dimensions(640, 480)
        val map = direct.copy(lenses = direct.lenses.take(2).mapIndexed { i, lens ->
            val base = VideoOption(size, false, 30, ColorProfile.REC_709, "codec", "video/hevc",
                1..50_000_000, lens.routes.first())
            val options = if (i == 0) listOf(base, base.copy(fps = 60))
                else listOf(base, base.copy(size = other), base.copy(size = other, fps = 60))
            lens.copy(video = VideoCapabilities(options, audio = audio))
        })
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { _, _, _, _, _, _, _ -> awaitCancellation() }, {},
            videoStream = { _, _, lens, _, _, _, _, report -> report(frame(lens.key)); awaitCancellation() })
        engine.start()
        engine.attach("preview", size, 1)
        engine.video(CameraIntent.SetMode(CameraMode.VIDEO))
        runCurrent()
        engine.video(CameraIntent.SetFrameRate(60))
        runCurrent()
        assertEquals(60, engine.state.value.video.settings?.option?.fps)
        engine.select(map.lenses.last().key)
        runCurrent()
        assertEquals(30, engine.state.value.video.settings?.option?.fps)
        engine.video(CameraIntent.SetVideoSize(other))
        runCurrent()
        assertEquals(other, engine.state.value.video.settings?.option?.size)
        assertEquals(30, engine.state.value.video.settings?.option?.fps)
    }

    @Test fun creativeEditsRespectModeAndProfileSpecificRates() {
        val lens = direct.lenses.first()
        val log = VideoOption(size, false, 30, ColorProfile.LOG, "codec", "video/hevc",
            1..50_000_000, lens.routes.first(), main10 = true)
        val rec = log.copy(fps = 24, profile = ColorProfile.REC_709, bitrateRange = 1..20_000_000)
        val active = lens.copy(timelapseOptions = listOf(log, rec))
        val status = CreativeStatus().admit(log)
        val lapse = CameraMode.TIMELAPSE
        assertEquals(status, status.configure(CameraIntent.SetTimelapseFps(24), lapse, active))
        assertEquals(status, status.configure(CameraIntent.SetLightPaintBlend(LightPaintBlendMode.ADDITIVE), lapse, active))
        assertEquals(status, status.configure(CameraIntent.SetTimelapseInterval(5000), CameraMode.LIGHT_PAINT, active))
        assertEquals(status.admit(rec), status.configure(CameraIntent.SetTimelapseProfile(TimelapseProfile.REC_709), lapse, active))
    }

    @Test fun singleReaderFallbackHonorsPreferredFormatAndLensCapabilities() {
        val both = direct.lenses.first().copy(rawSensorSupported = true, jpegSupported = true)
        val jpeg = false to true
        val raw = true to false
        val preview = false to false
        assertEquals(listOf(true to true, jpeg, raw, preview), both.stillStreamPlans(CaptureMode.CLEAN_JPEG))
        assertEquals(listOf(true to true, raw, jpeg, preview), both.stillStreamPlans(CaptureMode.RAW_BURST))
        assertEquals(listOf(jpeg, preview), both.copy(rawSensorSupported = false).stillStreamPlans(CaptureMode.RAW_DNG))
        assertEquals(listOf(raw, preview), both.copy(jpegSupported = false).stillStreamPlans(CaptureMode.CLEAN_JPEG))
    }

    @Test fun timerCannotFireOnADifferentOrUnconfirmedSetup() {
        val lens = direct.lenses.first()
        val status = CaptureStatus(mode = CaptureMode.CLEAN_JPEG, availableModes = CaptureMode.entries.toSet())
        val live = CameraState(CameraPhase.STREAMING, selectedKey = lens.key, capture = status)
        val shot = TimedStill(lens.key, status.mode)
        assertTrue(shot.validFor(live))
        assertEquals(CameraIntent.CaptureStill, shot.command)
        assertEquals(CameraIntent.StartBurst, shot.copy(format = CaptureMode.RAW_BURST).command)
        for (changed in listOf(live.copy(selectedKey = null), live.copy(mode = CameraMode.VIDEO),
            live.copy(phase = CameraPhase.OPENING), live.copy(presetBusy = true), live.copy(message = "unconfirmed"),
            live.copy(capture = status.copy(inFlight = true)), live.copy(capture = status.copy(availableModes = emptySet())),
            live.copy(capture = status.copy(mode = CaptureMode.RAW_DNG)))) assertTrue(!shot.validFor(changed))
    }

    @Test fun rejectedRawPreviewReturnsToCleanWithoutStartingATake() = runTest {
        val lens = direct.lenses.first()
        val clean = VideoOption(size, false, 30, ColorProfile.REC_709, "encoder", "video/hevc",
            1..100_000_000, lens.routes.first(), main10 = true)
        val raw = clean.copy(pipeline = VideoPipelineMode.RAW_ISP)
        val caps = VideoCapabilities(listOf(raw, clean), audio = AudioCapabilities(
            sources = listOf(MicSource.MIC), sampleRates = listOf(48_000), bitrates = listOf(192_000)))
        val map = direct.copy(lenses = listOf(lens.copy(video = caps)))
        val opened = mutableListOf<VideoPipelineMode>()
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { _, _, _, _, _, _, _ -> awaitCancellation() }, {},
            videoStream = { _, _, _, _, _, take, session, report ->
                opened += take.option.pipeline
                check(take.option.pipeline != VideoPipelineMode.RAW_ISP) { "Rejected by sensor" }
                assertTrue(!session.requested)
                report(frame(lens.key))
                awaitCancellation()
            })
        engine.start()
        engine.attach("display", size, 1)
        engine.video(CameraIntent.SetMode(CameraMode.VIDEO))
        runCurrent()
        engine.video(CameraIntent.SetPipeline(VideoPipelineMode.RAW_ISP))
        runCurrent()
        assertEquals(listOf(clean.pipeline, raw.pipeline, clean.pipeline), opened)
        assertEquals(CameraPhase.STREAMING, engine.state.value.phase)
        assertEquals(clean, engine.state.value.video.settings?.option)
        assertTrue(engine.state.value.video.error?.contains("RAW ISP") == true)
    }

    @Test fun twentyRapidSelectionsAwaitClosureAndFinishOnLatestLens() = runTest {
        val opened = mutableListOf<String>()
        val closed = mutableListOf<String>()
        var owners = 0
        var maxOwners = 0
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { direct }, { route, _, _, _, _, _, report ->
            opened += route.cameraId
            maxOwners = maxOf(maxOwners, ++owners)
            try {
                report(frame(route.cameraId))
                awaitCancellation()
            } finally {
                // Model the delay between CameraDevice.close() and its onClosed callback.
                withContext(NonCancellable) {
                    delay(35)
                    closed += route.cameraId
                    owners--
                }
            }
        }, {})
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        assertEquals(listOf("wide"), opened)
        repeat(20) { tap ->
            engine.select(if (tap % 2 == 0) "tele" else "front")
            advanceTimeBy(10)
        }
        advanceTimeBy(100)
        runCurrent()
        assertEquals(1, maxOwners)
        assertEquals(CameraPhase.STREAMING, engine.state.value.phase)
        assertEquals("front", engine.state.value.selectedKey)
        assertEquals("front", engine.state.value.telemetry?.openedId)
        assertEquals(opened.dropLast(1), closed)
        engine.stop()
        advanceTimeBy(100)
        assertEquals(opened, closed)
        assertEquals(0, owners)
    }

    @Test fun staleDetachAndLateFrameCannotReplaceNewSurface() = runTest {
        val callbacks = mutableMapOf<String, (CameraTelemetry) -> Unit>()
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { direct }, { route, surface, _, _, _, _, report ->
            callbacks[surface] = report
            report(frame(route.cameraId))
            awaitCancellation()
        }, {})
        engine.start()
        engine.attach("old", size, 1)
        runCurrent()
        engine.attach("new", size, 2)
        runCurrent()
        engine.detach(1)
        runCurrent()
        callbacks.getValue("old")(frame("stale"))
        assertEquals(CameraPhase.STREAMING, engine.state.value.phase)
        assertEquals("wide", engine.state.value.telemetry?.openedId)
        engine.detach(2)
        runCurrent()
        assertEquals(CameraPhase.WAITING_FOR_SURFACE, engine.state.value.phase)
        assertNull(engine.state.value.telemetry)
    }

    @Test fun stopReleasesStreamAndRestartDiscoversAgain() = runTest {
        var discoveries = 0
        var active = false
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { discoveries++; direct },
            { route, _, _, _, _, _, report ->
                active = true
                try {
                    report(frame(route.cameraId))
                    awaitCancellation()
                } finally {
                    active = false
                }
            }, {})
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        assertTrue(active)
        engine.stop()
        runCurrent()
        assertEquals(CameraPhase.STOPPED, engine.state.value.phase)
        assertNull(engine.state.value.telemetry)
        assertTrue(!active)
        engine.start()
        runCurrent()
        assertEquals(2, discoveries)
        assertTrue(active)
        assertEquals(CameraPhase.STREAMING, engine.state.value.phase)
    }

    private val manual = ManualCapabilities(
        supportsManualSensor = true, isoRange = 80..1600, exposureTimeRangeNs = 100L..50_000_000L,
        minFocusDistance = 5f, supportsManualFocus = true, supportsManualWb = true,
        supportsAeLock = true, supportsAfLock = true, supportsContinuousAf = true,
        aeCompensationRange = -6..6, aeCompensationStep = 0.5f, maxAeRegions = 1, maxAfRegions = 1,
    )
    private fun camera(id: String, limits: ManualCapabilities) = CameraInfo(
        id, true, listOf(size), orientation = 90, activeArray = Dimensions(4000, 3000), manual = limits,
    )

    @Test fun recordingEditsReachTheLiveStreamUntilFinalization() = runTest {
        val discovered = LensCapabilityMap.group(listOf(camera("main", manual).copy(maxDigitalZoom = 3f)))
        val lens = discovered.lenses.single()
        val option = VideoOption(size, false, 30, ColorProfile.REC_709, "codec", "video/hevc",
            1..50_000_000, lens.routes.first())
        val audio = AudioCapabilities(sources = listOf(MicSource.MIC), sampleRates = listOf(48_000),
            bitrates = listOf(192_000))
        val main = lens.copy(video = VideoCapabilities(listOf(option), audio = audio))
        val map = discovered.copy(lenses = listOf(main, main.copy(key = "another")))
        var opens = 0
        lateinit var live: kotlinx.coroutines.flow.StateFlow<ManualControls>
        lateinit var owner: VideoSession
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { _, _, _, _, _, _, _ -> awaitCancellation() }, {},
            videoStream = { _, _, active, _, controls, _, session, report ->
                opens++
                owner = session
                live = controls
                report(frame(active.key))
                awaitCancellation()
            })
        engine.start()
        engine.attach("preview", size, 1)
        engine.video(CameraIntent.SetMode(CameraMode.VIDEO))
        runCurrent()
        engine.video(CameraIntent.SetVideoZoom(8f))
        assertEquals(3f, owner.zoom.target, 0f)
        engine.video(CameraIntent.SetLensSelectionLocked(true))
        engine.select("another")
        runCurrent()
        assertEquals(1, opens)
        engine.video(CameraIntent.StartRecording)
        assertTrue(engine.state.value.video.lensSelectionLocked)
        engine.select("another")
        assertNull(owner.takeLens())
        assertEquals(RecordingPhase.RECORDING, engine.state.value.video.phase)
        assertEquals(3f, engine.state.value.video.zoomTarget, 0f)
        engine.video(CameraIntent.SetVideoZoom(2f))
        engine.video(CameraIntent.SetVideoZoom(Float.NaN))
        assertEquals(2f, owner.zoom.target, 0f)
        engine.control(CameraIntent.SetIso(400))
        engine.control(CameraIntent.SetShutter(50_000_000L))
        engine.control(CameraIntent.SetFocus(3f))
        engine.control(CameraIntent.SetWhiteBalance(WhiteBalance(4000, 10)))
        engine.control(CameraIntent.SetEv(2))
        engine.video(CameraIntent.SetMode(CameraMode.PHOTO))
        runCurrent()
        assertEquals(1, opens)
        assertEquals(CameraMode.VIDEO, engine.state.value.mode)
        assertEquals(ManualControls(iso = 400, exposureTimeNs = 1_000_000_000L / option.fps,
            focusDistance = 3f, whiteBalance = WhiteBalance(4000, 10)), live.value)
        engine.control(CameraIntent.SetIso(null))
        engine.control(CameraIntent.SetShutter(null))
        engine.control(CameraIntent.SetEv(2))
        assertEquals(2, live.value.evSteps)
        engine.video(CameraIntent.SetLensSelectionLocked(false))
        engine.select("another")
        assertEquals("another", owner.takeLens()?.key)
        engine.video(CameraIntent.StopRecording)
        val final = live.value
        engine.control(CameraIntent.SetIso(800))
        engine.video(CameraIntent.SetVideoZoom(1f))
        assertEquals(2f, engine.state.value.video.zoomTarget, 0f)
        assertEquals(RecordingPhase.STOPPING, engine.state.value.video.phase)
        assertEquals(final, live.value)
    }

    @Test fun sliderUpdatesStayInSessionAndNeverBecomeTelemetry() = runTest {
        val map = LensCapabilityMap.group(listOf(camera("main", manual)))
        var opens = 0
        lateinit var report: (CameraTelemetry) -> Unit
        lateinit var settings: kotlinx.coroutines.flow.StateFlow<ManualControls>
        val measured = frame("main").copy(capture = CaptureTelemetry(iso = 150, exposureTimeNs = 15_000_000L))
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map }, { _, _, _, _, _, controls, publish ->
            opens++
            report = publish
            settings = controls
            publish(measured)
            awaitCancellation()
        }, {})
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        engine.control(CameraIntent.SetLocks(true, true))
        assertTrue(settings.value.aeLocked && settings.value.afLocked)
        for (iso in 300..400) engine.control(CameraIntent.SetIso(iso))
        engine.control(CameraIntent.SetFocus(3f))
        engine.control(CameraIntent.SetWhiteBalance(WhiteBalance(4000, 10)))
        runCurrent()
        val requested = ManualControls(iso = 400, focusDistance = 3f, whiteBalance = WhiteBalance(4000, 10))
        assertEquals(1, opens)
        assertEquals(requested, settings.value)
        assertEquals(measured, engine.state.value.telemetry)
        report(measured.copy(capture = CaptureTelemetry(iso = 398)))
        assertEquals(requested, engine.state.value.controls)
        assertEquals(398, engine.state.value.telemetry?.capture?.iso)
        assertNull(engine.state.value.telemetry?.capture?.exposureTimeNs)
        engine.control(CameraIntent.SetIso(null))
        engine.control(CameraIntent.SetWhiteBalance(null))
        engine.control(CameraIntent.SetFocus(null))
        assertEquals(ManualControls(), settings.value)
    }

    @Test fun evSurvivesLensStepChangesAndManualExposureIgnoresVolumeEv() = runTest {
        val map = LensCapabilityMap.group(listOf(camera("half", manual),
            camera("third", manual.copy(aeCompensationStep = 1f / 3f))))
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { route, _, _, _, _, _, report -> report(frame(route.cameraId)); awaitCancellation() }, {})
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        engine.control(CameraIntent.SetEv(-2))
        engine.select("third")
        runCurrent()
        assertEquals(-3, engine.state.value.controls.evSteps)
        engine.control(CameraIntent.SetIso(400))
        engine.control(CameraIntent.SetEv(3))
        engine.control(CameraIntent.SetIso(null))
        assertEquals(-3, engine.state.value.controls.evSteps)
        engine.select("half")
        runCurrent()
        assertEquals(-2, engine.state.value.controls.evSteps)
    }

    @Test fun coalescedModeRoundTripKeepsTheOriginalOwnerUsable() = runTest {
        val map = LensCapabilityMap.group(listOf(camera("main", manual)))
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map },
            { route, _, _, _, _, _, report -> report(frame(route.cameraId)); awaitCancellation() }, {})
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        engine.video(CameraIntent.SetMode(CameraMode.VIDEO))
        engine.video(CameraIntent.SetMode(CameraMode.PHOTO))
        runCurrent()
        engine.control(CameraIntent.SetIso(400))
        assertEquals(400, engine.state.value.controls.iso)
    }

    @Test fun switchingLensesClampsBeforeOpeningAndClearsMetering() = runTest {
        val limited = manual.copy(isoRange = 100..400, minFocusDistance = 0f, supportsManualFocus = false,
            supportsManualWb = false, exposureTimeRangeNs = 100L..1_000_000L)
        val map = LensCapabilityMap.group(listOf(camera("main", manual), camera("fixed", limited),
            camera("auto", ManualCapabilities())))
        val opened = mutableListOf<ManualControls>()
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map }, { route, _, _, _, _, controls, report ->
            opened += controls.value
            report(frame(route.cameraId))
            awaitCancellation()
        }, {})
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        val tap = MeteringPoint(0.3f, 0.7f, Dimensions(size.height, size.width), 0)
        engine.control(CameraIntent.TapToFocus(tap))
        assertEquals(tap, engine.state.value.controls.meteringPoint)
        engine.select("fixed")
        runCurrent()
        assertNull(opened.last().meteringPoint)
        engine.select("main")
        runCurrent()
        engine.control(CameraIntent.SetIso(1200))
        engine.control(CameraIntent.SetShutter(12_000_000L))
        engine.control(CameraIntent.SetFocus(3f))
        engine.control(CameraIntent.SetWhiteBalance(WhiteBalance(7000)))
        engine.select("fixed")
        runCurrent()
        assertEquals(ManualControls(iso = 400, exposureTimeNs = 1_000_000L), opened.last())
        engine.select("auto")
        runCurrent()
        assertEquals(ManualControls(), opened.last())
    }

    @Test fun rejectedPhysicalSurfaceFallsBackToLogicalZoom() = runTest {
        val parent = CameraInfo("cluster", true, listOf(size), logical = true, children = setOf("tele"),
            focalLengthsMm = listOf(4f), sensorSizeMm = SensorSizeMm(6f, 4f), zoomRatioRange = 1f..4f)
        val child = CameraInfo("tele", false, listOf(size), focalLengthsMm = listOf(8f),
            sensorSizeMm = parent.sensorSizeMm)
        val map = LensCapabilityMap.group(listOf(parent, child))
        val attempts = mutableListOf<LensRoute>()
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map }, { route, _, _, _, _, _, report ->
            attempts += route
            if (route is LensRoute.LogicalPhysicalSurface) error("Physical output rejected")
            report(CameraTelemetry(route.cameraId, child.id, 8f, 2f, null))
            awaitCancellation()
        }, {})
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        assertEquals(2, attempts.size)
        assertTrue(attempts.first() is LensRoute.LogicalPhysicalSurface)
        assertTrue(attempts.last() is LensRoute.LogicalZoomRatio)
        assertEquals(CameraPhase.STREAMING, engine.state.value.phase)
        assertEquals(child.id, engine.state.value.telemetry?.activePhysicalId)
        assertNull(engine.state.value.message)
    }

    @Test fun immediateResumeCannotSkipPendingClose() = runTest {
        val events = mutableListOf<String>()
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { direct }, { _, _, _, _, _, _, _ ->
            events += "open"
            try { awaitCancellation() } finally { events += "close" }
        }, {})
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        engine.stop()
        engine.start()
        runCurrent()
        assertEquals(listOf("open", "close", "open"), events)
    }

    @Test fun mismatchedSurfaceNeverOpensAndCanRecover() = runTest {
        var opens = 0
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { direct }, { route, _, _, _, _, _, report ->
            opens++
            report(frame(route.cameraId))
            awaitCancellation()
        }, {})
        engine.start()
        engine.attach("preview", Dimensions(size.height, size.width), 1)
        advanceTimeBy(2_000)
        assertEquals(0, opens)
        assertEquals(CameraPhase.ERROR, engine.state.value.phase)
        engine.attach("preview", size, 1)
        runCurrent()
        assertEquals(1, opens)
        assertEquals(CameraPhase.STREAMING, engine.state.value.phase)
    }

    @Test fun pinnedOutputNeedsEvidenceFromItsOwnPhysicalCamera() = runTest {
        val parent = CameraInfo("cluster", true, listOf(size), logical = true, children = setOf("tele"))
        val child = CameraInfo("tele", false, listOf(size))
        val map = LensCapabilityMap.group(listOf(parent, child))
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map }, { _, _, _, _, _, _, report ->
            val other = frame(parent.id).copy(activePhysicalId = "wide")
            report(other)
            delay(50)
            report(other.copy(outputPhysicalId = child.id))
            awaitCancellation()
        }, {})
        engine.start()
        engine.attach("preview", size, 1)
        runCurrent()
        assertTrue(engine.state.value.message != null)
        advanceTimeBy(100)
        assertNull(engine.state.value.message)
        assertEquals(child.id, engine.state.value.telemetry?.outputPhysicalId)
    }
}
