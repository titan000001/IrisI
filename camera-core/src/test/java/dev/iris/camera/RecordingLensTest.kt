package dev.iris.camera

import org.junit.Assert.*
import org.junit.Test

class RecordingLensTest {
    private val size = Dimensions(640, 480)
    private val route = LensRoute.LogicalZoomRatio("parent", listOf(size), 90, 1f)
    private val option = VideoOption(size, false, 30, ColorProfile.LOG, "codec", "video/hevc", 1..100, route)
    private val lens = LensCapabilities("wide", "parent", "wide", Facing.BACK, emptyList(), size,
        listOf(route), false, emptySet(), null, null, video = VideoCapabilities(listOf(option)))

    @Test fun onlyMatchingLogicalStreamCanReuseSession() {
        assertTrue(option.canZoomTo(option.copy(route = route.copy(ratio = .7f))))
        assertFalse(option.canZoomTo(option.copy(route = route.copy(cameraId = "another"))))
        assertTrue(lens.producers(option.copy(pipeline = VideoPipelineMode.RAW_ISP)).isEmpty())
        assertTrue(lens.producers(option.copy(fps = 60)).isEmpty())
    }

    @Test fun switchingDoesNotStopOrRestartTake() {
        var state = VideoStatus()
        val owner = VideoSession(activate = { _, _ -> }) { state = it(state) }
        owner.requestLens(lens)
        assertNull(owner.takeLens())
        owner.start()
        owner.requestLens(lens)
        assertEquals(lens, owner.takeLens())
        assertEquals(lens.key, state.switchingTo)
        owner.settle()
        assertEquals(RecordingPhase.RECORDING, state.phase)
        owner.stop()
        owner.requestLens(lens)
        assertNull(owner.takeLens())
        assertEquals(RecordingPhase.STOPPING, state.phase)
    }

    @Test fun failedSwitchKeepsThePreviousCropAndSuccessfulSwitchResetsItOnce() {
        var switched = 0
        val session = VideoSession(initialZoom = 2f, activate = { _, _ -> switched++ }) {}
        val original = session.zoom
        session.confirmLens(lens.key, lens, option)
        assertSame(original, session.zoom)
        assertEquals(2f, session.zoom.applied, 0f)
        assertEquals(0, switched)
        session.confirmLens(lens.key, lens.copy(key = "next"), option)
        assertEquals(1f, session.zoom.applied, 0f)
        assertEquals(1, switched)
    }
}
