package dev.iris.render

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistogramCadenceTest {
    @Test fun onlySubmittedSamplesAdvanceTheClock() {
        val clock = HistogramCadence()
        assertTrue(clock.due(0))
        clock.submitted(0)
        assertFalse(clock.due(74_999_999))
        assertTrue(clock.due(75_000_000))
        assertTrue(clock.due(100_000_000))
        clock.submitted(100_000_000)
        assertFalse(clock.due(150_000_000))
    }
}
