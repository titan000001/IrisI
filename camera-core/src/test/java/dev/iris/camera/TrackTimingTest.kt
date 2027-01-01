package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackTimingTest {
    @Test fun acceptsStrictlyIncreasingTimestampsAndTracksGaps() {
        val timing = TrackTiming()
        assertTrue(timing.accept(0))
        assertTrue(timing.accept(33_333))
        assertTrue(timing.accept(133_334))
        assertEquals(3, timing.samples)
        assertEquals(0, timing.regressions)
        assertEquals(0, timing.droppedNegative)
        assertEquals(100_001, timing.maxGapUs)
        assertEquals(1, timing.gapsOver100Ms)
    }

    @Test fun rejectsNegativeRegressionAndDuplicateTimestamps() {
        val timing = TrackTiming()
        assertFalse(timing.accept(-1))
        assertTrue(timing.accept(1_000))
        assertFalse(timing.accept(1_000))
        assertFalse(timing.accept(900))
        assertTrue(timing.accept(1_001))
        assertEquals(2, timing.samples)
        assertEquals(2, timing.regressions)
        assertEquals(1, timing.droppedNegative)
        assertEquals(1_001, timing.lastUs)
        assertEquals(1, timing.maxGapUs)
    }

    @Test fun summaryReportsAllCounters() {
        val timing = TrackTiming()
        timing.accept(0)
        timing.accept(200_000)
        timing.accept(-5)
        timing.accept(100_000)
        assertEquals(
            "samples=2 regressions=1 droppedNegative=1 maxGapMs=200.0 gapsOver100ms=1",
            timing.summary(),
        )
    }
}
