package dev.iris.render

import dev.iris.camera.LightPaintBlendMode.*
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class MonitoringMathTest {
    @Test fun blackWhiteAndRedUseIndependentBinsAndIgnoreAlpha() {
        val rgba = ByteBuffer.wrap(byteArrayOf(0,0,0,-1, -1,-1,-1,0, -1,0,0,-1))
        val h = MonitoringMath.histogram(rgba)
        assertEquals(64, h.luma.size)
        assertEquals(.5f, h.luma.first(), 0f)
        assertEquals(.5f, h.luma.last(), 0f)
        assertEquals(.5f, h.luma[13], 0f)
        assertEquals(1f, h.red.last(), 0f)
        assertEquals(1f, h.blue.first(), 0f)
        assertEquals(h.green, h.blue)
        assertEquals(h.luma.sum(), h.red.sum(), 0f)
    }

    @Test fun zebraBoundaryIsInclusiveAndClamped() {
        assertEquals(.7f, MonitoringMath.zebraThreshold(0), 0f)
        assertEquals(1f, MonitoringMath.zebraThreshold(110), 0f)
        val threshold = MonitoringMath.zebraThreshold(95)
        assertTrue(.95f >= threshold)
        assertFalse(.949f >= threshold)
    }

    @Test fun lightenKeepsTheBrightestChannelWhileAdditiveSaturates() {
        assertEquals(.7f, MonitoringMath.blend(.7f, .2f, LIGHTEN), 0f)
        assertEquals(.8f, MonitoringMath.blend(.1f, .8f, LIGHTEN), 0f)
        assertEquals(.515625f, MonitoringMath.blend(.5f, .5f, ADDITIVE), 0f)
        assertEquals(1f, MonitoringMath.blend(.99f, 1f, ADDITIVE), 0f)
    }

    @Test fun timelapseDoesNotDriftOrEmitCatchupBursts() {
        val clock = IntervalClock(1000, 24)
        assertTrue(clock.due(1_000_000_000))
        assertFalse(clock.due(1_999_999_999))
        assertTrue(clock.due(2_030_000_000))
        assertTrue(clock.due(3_000_000_000))
        assertTrue(clock.due(8_010_000_000))
        assertFalse(clock.due(8_050_000_000))
        assertEquals(1_000_000_000L, clock.ptsNs(0))
        assertEquals(1_041_666_666L, clock.ptsNs(1))
        assertEquals(2_000_000_000L, clock.ptsNs(24))
        assertEquals(2_000_000_000L, IntervalClock(5000, 30).ptsNs(30))
    }

    @Test fun waveformAndParadeBinByColumnAndRowWhenRequested() {
        val rgba = ByteBuffer.wrap(byteArrayOf(
            -1, 0, 0, -1,   // left pixel: pure red
            0, 0, -1, -1,   // right pixel: pure blue
        ))
        val h = MonitoringMath.histogram(rgba, width = 2, height = 1, includeScopes = true)
        assertEquals(MonitoringMath.SCOPE_COLUMNS, h.scopeColumns)
        assertEquals(MonitoringMath.SCOPE_ROWS, h.scopeRows)
        val grid = MonitoringMath.SCOPE_COLUMNS * MonitoringMath.SCOPE_ROWS
        assertEquals(grid, h.waveform.size)
        assertEquals(grid, h.paradeR.size)
        assertEquals(1f, h.paradeR[15 * MonitoringMath.SCOPE_COLUMNS + 0], 0f)
        assertEquals(1f, h.paradeB[15 * MonitoringMath.SCOPE_COLUMNS + MonitoringMath.SCOPE_COLUMNS / 2], 0f)
    }
}
