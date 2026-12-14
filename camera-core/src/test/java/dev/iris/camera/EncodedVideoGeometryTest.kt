package dev.iris.camera

import org.junit.Assert.*
import org.junit.Test

class EncodedVideoGeometryTest {
    @Test fun largestAdmittedNativeStreamOnly() {
        val sensor = Dimensions(5000, 3750)
        val gate = Dimensions(3328, 2500)
        val small = Dimensions(1600, 1200)
        val wide = Dimensions(3200, 1800)
        val sizes = listOf(small, gate, wide, gate, Dimensions(3200, 1799), Dimensions(2000, 2000))
        assertEquals(listOf(VideoResolution(gate, true), VideoResolution(wide, false),
            VideoResolution(small, false)), EncodedVideoLadder.candidates(sizes, sensor))
        assertEquals(listOf(VideoResolution(wide, false)), EncodedVideoLadder.candidates(sizes, null))
        assertEquals(VideoResolution(small, true), EncodedVideoLadder.candidates(sizes - setOf(gate), sensor).last())
    }

    @Test fun supportsNonFourThreeAndRejectsSilentDrops() {
        val sensor = Dimensions(3200, 4800)
        val native = Dimensions(2400, 1600)
        val rotated = Dimensions(1600, 2400)
        assertTrue(VideoCrop.native(native, sensor))
        assertTrue(VideoOutputGeometry.matches(native, rotated))
        assertFalse(VideoOutputGeometry.matches(native, Dimensions(1200, 800)))
        assertTrue(EncodedVideoLadder.candidates(emptyList(), sensor).isEmpty())
    }

    @Test fun clampToChosenEncoderOnly() {
        val range = 400_000..123_000_000
        assertEquals(range.first, EncodedVideoProbe.bitrateForEncoder(1, range))
        assertEquals(range.last, EncodedVideoProbe.bitrateForEncoder(200_000_000, range))
        assertEquals(100_000_000, EncodedVideoProbe.bitrateForEncoder(100_000_000, range))
    }

    @Test fun rejectBlackAndHistoricalHlgRegression() {
        assertFalse(EncodedVideoInspection.Luma(0.0, 0.0).passes(false))
        assertFalse(EncodedVideoInspection.Luma(1.0, 3.0).passes(true))
        assertTrue(EncodedVideoInspection.Luma(35.0, 200.0).passes(true))
    }

    @Test fun blackMidpointRetriesAndStopsAtFirstGoodFrame() {
        val offsets = mutableListOf<Long>()
        val result = EncodedVideoInspection.verifyFrames(1000, hlg = true) { time ->
            offsets += time
            if (time == 500L) EncodedVideoInspection.Luma(1.0, 3.0)
            else EncodedVideoInspection.Luma(42.0, 107.0)
        }
        assertEquals(listOf(500L, 250L), offsets)
        assertEquals(250L, result.first)
        assertTrue(result.second.passes(true))
    }

    @Test fun everyProbeBlackStillFails() {
        val result = EncodedVideoInspection.verifyFrames(1000, hlg = false) {
            EncodedVideoInspection.Luma(0.0, 0.0)
        }
        assertFalse(result.second.passes(false))
    }
}
