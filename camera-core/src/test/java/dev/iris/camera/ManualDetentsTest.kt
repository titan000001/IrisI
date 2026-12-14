package dev.iris.camera

import org.junit.Assert.*
import org.junit.Test

class ManualDetentsTest {
    @Test fun isoThirdsKeepNonstandardEndpoints() {
        assertEquals(listOf(47, 50, 64, 80, 100, 125, 160, 200, 250, 320, 396),
            ManualDetents.isoStops(47..396))
    }

    @Test fun shutterIncludesFastReciprocalsAndLongPhotographicThirds() {
        val stops = ManualDetents.shutterStops(123_456L..8_123_456_789L)
        assertEquals(123_456L, stops.first())
        assertEquals(listOf(125_000L, 156_250L, 200_000L), stops.drop(1).take(3))
        assertTrue(16_666_667L in stops)
        assertEquals(listOf(1_000L, 1_300L, 1_600L, 2_000L, 2_500L, 3_200L, 4_000L, 5_000L, 6_000L, 8_000L)
            .map { it * 1_000_000L } + 8_123_456_789L, stops.filter { it >= 1_000_000_000L })
        assertTrue(stops.zipWithNext().all { (a, b) -> a < b })
    }

    @Test fun emptyInvalidAndSingleDetentRanges() {
        assertTrue(ManualDetents.isoStops(0..100).isEmpty())
        assertTrue(ManualDetents.shutterStops(200L..10L).isEmpty())
        assertEquals(listOf(123), ManualDetents.isoStops(123..123))
        assertEquals(listOf(375L), ManualDetents.shutterStops(375L..375L))
    }
}
