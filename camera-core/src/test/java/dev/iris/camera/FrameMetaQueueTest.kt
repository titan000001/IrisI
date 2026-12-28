package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameMetaQueueTest {
    @Test fun emptyQueueReturnsNull() {
        val q = FrameMetaQueue<String>()
        assertNull(q.match(1_000_000L))
    }

    @Test fun matchesExactAndNearestWithinTolerance() {
        val q = FrameMetaQueue<String>()
        q.push(10_000_000L, "wide")
        q.push(43_000_000L, "tele")
        assertEquals("wide", q.match(10_000_000L))
        assertEquals("wide", q.match(11_500_000L))
        assertEquals("tele", q.match(42_500_000L))
    }

    @Test fun wrapsAroundRingBufferWithoutLosingLatest() {
        val q = FrameMetaQueue<Int>()
        for (i in 1..40) q.push(i * 10_000_000L, i)
        assertEquals(40, q.match(400_000_000L))
        assertEquals(20, q.match(200_000_000L))
        assertNull(q.match(80_000_000L))
        q.clear()
        assertNull(q.match(400_000_000L))
        q.push(500_000_000L, 50)
        assertNull(q.match(400_000_000L))
    }

    @Test fun invalidOrDistantFramesNeverBorrowTheNewestMetadata() {
        val q = FrameMetaQueue<String>()
        q.push(10L, "a")
        q.push(20L, "b")
        assertNull(q.match(0L))
        assertNull(q.match(Long.MIN_VALUE))
        assertNull(q.match(20L, -1L))
        assertNull(q.match(15L, 4L))
        assertNull(q.match(3_000_000L))
        assertEquals("b", q.match(15L, 5L))
        assertEquals("a", q.match(10L, 0L))
    }
}
