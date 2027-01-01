package dev.iris.render

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewPacingTest {
    @Test fun steadyStateExcludesStartGapAndCountsLateFramesAtSelectedRate() {
        val pacing = PreviewPacing(30)
        pacing.swapped(0, 0)
        pacing.clearWindow()
        var t = 500_000_000L
        pacing.swapped(t, t)
        repeat(99) {
            t += if (it == 98) 50_000_000L else 33_000_000L
            pacing.swapped(t, t)
        }
        pacing.swapped(t + 33_000_000, t + 80_000_000)
        assertEquals(33, pacing.percentileMs(95))
        assertEquals(50, pacing.percentileMs(99))
        assertEquals(2L, pacing.lateSwaps)
        assertEquals(1L, pacing.lateSources)
        pacing.clearWindow()
        assertEquals(0, pacing.percentileMs(99))
        assertEquals(0L, pacing.lateSwaps)
        val fast = PreviewPacing(60)
        fast.swapped(0, 0)
        fast.swapped(25_000_000, 25_000_000)
        assertEquals(1L, fast.lateSwaps)
    }

    @Test fun recordingIncludesStartHitchButExcludesIdleTimeFromRate() {
        val pacing = PreviewPacing()
        pacing.swapped(1, 1)
        pacing.clearWindow()
        pacing.swapped(40_000_001, 200_000_001)
        assertEquals(0.0, pacing.swapFps, 0.0)
        pacing.swapped(80_000_001, 240_000_001)
        assertEquals(25.0, pacing.swapFps, 0.001)
        assertEquals(200_000_000L, pacing.maxSwapGapNs)
        assertEquals(160_000_000L, pacing.maxAddedDelayNs)
    }

    @Test fun separatesInputGapsFromExtraDisplayDelayAcrossWindows() {
        val pacing = PreviewPacing()
        pacing.swapped(1000, 10)
        pacing.swapped(1100, 110)
        assertEquals(100L, pacing.maxSourceGapNs)
        assertEquals(0L, pacing.maxAddedDelayNs)
        pacing.clearWindow()
        pacing.swapped(1133, 190)
        pacing.swapped(1166, 200)
        assertEquals(33L, pacing.maxSourceGapNs)
        assertEquals(80L, pacing.maxSwapGapNs)
        assertEquals(47L, pacing.maxAddedDelayNs)
    }
}
