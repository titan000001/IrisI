package dev.iris.camera

import org.junit.Assert.*
import org.junit.Test

class FramePairingTest {
    private class Buffer : AutoCloseable {
        var closes = 0
        override fun close() { closes++ }
    }
    private val pairs = mutableListOf<Pair<Buffer, String>>()
    private val drops = mutableListOf<String>()
    private val frames = FramePairing<Buffer, String>(2, 100, { i, r -> pairs.add(i to r) }, { drops.add(it) })

    @Test fun longIntegrationKeepsFiveFullSecondsOfHeadroomInEitherArrivalOrder() {
        assertEquals(5_000L, RawCaptureLifecycle.timeoutMs(0))
        assertEquals(13_001L, RawCaptureLifecycle.timeoutMs(8_000_000_001L))
        val wait = RawCaptureLifecycle.timeoutMs(24_000_000_000L)
        assertEquals(29_000L, wait)
        val early = Buffer()
        frames.image(11, early, 0, wait)
        frames.result(12, "late image", 1, wait)
        frames.expire(28_999L)
        assertEquals(0, early.closes)
        frames.result(11, "early image", 28_999L)
        frames.image(12, Buffer(), 29_000L)
        assertEquals(2, pairs.size)
        assertTrue(drops.isEmpty())
    }

    @Test fun shorterDeadlineCanExpireBeforeEarlierLongRequest() {
        frames.result(1, "long", 0, RawCaptureLifecycle.timeoutMs(8_000_000_000L))
        frames.result(2, "short", 5, RawCaptureLifecycle.timeoutMs(0))
        assertEquals(5_005L, frames.deadline)
        frames.expire(5_005L)
        assertEquals(1, drops.size)
        assertEquals(13_000L, frames.deadline)
        frames.image(1, Buffer(), 12_999L)
        assertEquals("long", pairs.single().second)
    }

    @Test fun outOfOrderResultsAndImagesPairExactlyOnce() {
        val a = Buffer()
        val b = Buffer()
        frames.image(90, a, 0)
        frames.result(30, "b", 1)
        assertTrue(pairs.isEmpty())
        frames.image(30, b, 2)
        frames.result(90, "a", 3)
        frames.clear()
        assertEquals(listOf(b to "b", a to "a"), pairs)
        assertEquals(0, a.closes + b.closes)
        assertNull(frames.deadline)
        assertTrue(drops.isEmpty())
    }

    @Test fun expiryUsesArrivalTimeAndCountsOnlyResults() {
        val a = Buffer()
        frames.image(1_000_000, a, 0)
        frames.result(7, "b", 5)
        frames.expire(99)
        assertEquals(0, a.closes)
        frames.expire(100)
        assertEquals(1, a.closes)
        assertEquals(105L, frames.deadline)
        assertTrue(drops.isEmpty())
        frames.expire(105)
        frames.clear()
        assertEquals(1, drops.size)
        assertEquals(1, a.closes)
        assertNull(frames.deadline)
    }

    @Test fun duplicatesPressureAndShutdownReleaseEachBufferOnce() {
        val buffers = List(4) { Buffer() }
        frames.image(30, buffers[0], 0)
        frames.image(30, buffers[1], 1)
        assertEquals(1, buffers.first().closes)
        frames.image(10, buffers[2], 2)
        frames.image(20, buffers[3], 3)
        assertEquals(1, buffers[1].closes)
        assertTrue(frames.relievePressure())
        assertEquals(1, buffers[2].closes)
        frames.clear()
        assertFalse(frames.relievePressure())
        assertTrue(buffers.all { it.closes == 1 })
        assertTrue(drops.isEmpty())
    }

    @Test fun resultPressureAndTeardownReturnOneCallbackPerRequest() {
        frames.result(1, "a", 0)
        frames.result(2, "b", 1)
        frames.result(3, "c", 2)
        assertEquals(1, drops.size)
        frames.image(2, Buffer(), 3)
        frames.clear()
        frames.clear()
        assertEquals(1, pairs.size)
        assertEquals(2, drops.size)
    }

    @Test fun queuedVideoMetadataDoesNotNeedMoreImageLeases() {
        val video = FramePairing<Buffer, String>(2, 500, { image, value -> pairs.add(image to value) },
            { drops.add(it) }, resultCapacity = 8)
        for (i in 1L..8L) video.result(i, "frame$i", i)
        for (i in 8L downTo 1L) video.image(i, Buffer(), 10)
        assertTrue(drops.isEmpty())
        assertEquals((8 downTo 1).map { "frame$it" }, pairs.map { it.second })
        val first = Buffer()
        video.image(11, first, 12)
        video.image(12, Buffer(), 13)
        video.image(13, Buffer(), 14)
        assertEquals(1, first.closes)
        video.clear()
    }

    @Test fun closeWaitsForAllAcceptedWritesAndRejectsLatePairs() {
        val life = RawCaptureLifecycle(2)
        assertFalse(life.beginWrite(8, null))
        assertFalse(life.beginWrite(8, 9))
        assertTrue(life.beginWrite(8, 8))
        assertTrue(life.beginWrite(9, 9))
        assertFalse(life.beginWrite(10, 10))
        life.stop()
        life.finishWrite()
        assertFalse(life.drained)
        assertFalse(life.beginWrite(11, 11))
        life.finishWrite()
        assertTrue(life.drained)
    }

    @Test fun nativeSizesOnlyWithFullPixelArrayPreferred() {
        val cropped = Dimensions(1024, 768)
        val active = Dimensions(2048, 1536)
        val pixel = Dimensions(2112, 1584)
        assertEquals(pixel, RawSensorGeometry.select(listOf(active, cropped, pixel), pixel, active))
        assertEquals(active, RawSensorGeometry.select(listOf(active, cropped), pixel, active))
        assertNull(RawSensorGeometry.select(listOf(cropped), pixel, active))
    }

    @Test fun orientationIsDerivedFromCaptureRotation() {
        assertEquals(listOf(1, 6, 3, 8), listOf(0, 90, 180, -90).map(::exifRotation))
    }
}
