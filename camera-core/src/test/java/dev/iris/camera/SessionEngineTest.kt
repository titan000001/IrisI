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

    @Test fun twentyRapidSelectionsAwaitClosureAndFinishOnLatestLens() = runTest {
        val opened = mutableListOf<String>()
        val closed = mutableListOf<String>()
        var owners = 0
        var maxOwners = 0
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { direct }, { route, _, _, report ->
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
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { direct }, { route, surface, _, report ->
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
            { route, _, _, report ->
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

    @Test fun rejectedPhysicalSurfaceFallsBackToLogicalZoom() = runTest {
        val parent = CameraInfo("cluster", true, listOf(size), logical = true, children = setOf("tele"),
            focalLengthsMm = listOf(4f), sensorSizeMm = SensorSizeMm(6f, 4f), zoomRatioRange = 1f..4f)
        val child = CameraInfo("tele", false, listOf(size), focalLengthsMm = listOf(8f),
            sensorSizeMm = parent.sensorSizeMm)
        val map = LensCapabilityMap.group(listOf(parent, child))
        val attempts = mutableListOf<LensRoute>()
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map }, { route, _, _, report ->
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
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { direct }, { _, _, _, _ ->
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
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { direct }, { route, _, _, report ->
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
        val engine = SessionEngine<String>(backgroundScope, Mutex(), { map }, { _, _, _, report ->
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
