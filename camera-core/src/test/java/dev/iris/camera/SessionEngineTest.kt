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
        engine.monitor(CameraIntent.SetFrameGuide(FrameGuide.GRID_3X3))
        runCurrent()
        assertEquals(1, opened)
        engine.select("tele")
        runCurrent()
        assertEquals(2, opened)
        assertEquals(MonitoringSettings(true, false, 70, true, false, FrameGuide.GRID_3X3),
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
