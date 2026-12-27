package dev.iris.render

import org.junit.Assert.*
import org.junit.Test

class RecordingTransformTest {
    @Test fun portraitMirrorIsHorizontalAfterPlayback() {
        assertEquals(RecordingTransform(2, false, true), RecordingTransform.relative(270, true, 0, 90))
        assertEquals(RecordingTransform(2, false, false), RecordingTransform.relative(90, false, 0, 270))
        assertEquals(RecordingTransform(0, false, true), RecordingTransform.relative(270, true, 0, 270))
    }
    @Test fun landscapeKeepsUprightFrontAndRear() {
        assertEquals(RecordingTransform(0, true, false), RecordingTransform.relative(270, true, 90, 180))
        assertEquals(RecordingTransform(0, false, false), RecordingTransform.relative(90, false, 270, 0))
        assertEquals(1, RecordingTransform.relative(180, false, 0, 90).turns)
    }
    @Test fun resetSensorClockKeepsAudioTimeAndMonotonicMicros() {
        val clock = RecordingClock()
        val first = clock.pts(1_000_000_000, 1_010_000_000, 0)
        clock.resetProducer()
        val next = clock.pts(200, 1_350_000_000, first)
        assertEquals(350_000_000, next - first)
        assertTrue(clock.pts(199, 1_360_000_000, next) / 1000 > next / 1000)
    }
}
