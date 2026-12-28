package dev.iris.camera

import org.junit.Assert.*
import org.junit.Test

class PcmBufferTest {
    @Test fun codecBackpressureKeepsSamplesInOrderAndOnlyRecyclesReleasedBuffers() {
        val q = PcmBuffer(channels = 2, capacity = 2)
        val first = q.acquire()
        first.samples[0] = 42
        q.publish(first)
        val second = q.acquire()
        assertNotSame(first, second)
        q.publish(second)
        assertSame(first, q.peek())
        assertEquals(42, q.peek()!!.samples[0].toInt())
        q.release(first)
        assertSame(first, q.acquire())
        assertSame(second, q.peek())
        q.release(second)
        assertNull(q.peek())
    }

    @Test fun fractionalPacketDurationDoesNotAccumulateRoundingError() {
        for (rate in listOf(44_100, 48_000)) {
            val c = PcmClock(rate)
            c.start(9_100_000_000L, 1024, 9_000_000_000L)
            repeat(rate) { c.advance(1024) }
            assertEquals(9_000_000L + 1_024_000_000L, c.nextUs)
        }
    }

    @Test fun missingOrImplausibleHardwareTimestampsUseTheReadTime() {
        for (time in listOf(null, 0L, 1_000_000L, 30_000_000_000L)) {
            val c = PcmClock(48_000)
            c.start(8_020_000_000L, 960, time)
            assertEquals(8_000_000L, c.nextUs)
        }
    }
}
