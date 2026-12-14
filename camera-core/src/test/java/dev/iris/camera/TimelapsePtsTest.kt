package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelapsePtsTest {
    @Test fun frameSpacingDoesNotAccumulateRoundingError() {
        for (fps in CreativeStatus.rates) {
            assertEquals(0L, timelapsePtsUs(0, fps))
            for (n in 1L..(fps * 10).toLong()) {
                val delta = timelapsePtsUs(n, fps) - timelapsePtsUs(n - 1, fps)
                assertTrue(delta in (1_000_000L / fps)..(1_000_000L / fps + 1L))
            }
            assertEquals(3_600_000_000L, timelapsePtsUs(3600L * fps, fps))
        }
    }
}
