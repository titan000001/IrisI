package dev.iris.camera

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DngMetadataTest {
    private fun tiff(order: ByteOrder = ByteOrder.LITTLE_ENDIAN): ByteBuffer =
        ByteBuffer.allocate(88).order(order).apply {
            putShort(if (order == ByteOrder.BIG_ENDIAN) 0x4d4d else 0x4949)
            putShort(42).putInt(8).putShort(4)
            putShort(0x8827.toShort()).putShort(3).putInt(1).putShort(744).putShort(0)
            for ((i, tag) in listOf(0x829a, 0x829d, 0x920a).withIndex()) {
                putShort(tag.toShort()).putShort(5).putInt(1).putInt(64 + i * 8)
            }
            position(64)
            putInt(4_000_000_000L.toInt()).putInt(1_000_000_000)
            putInt(185).putInt(100).putInt(681).putInt(100)
        }

    @Test fun readsBothByteOrdersAndUnsignedExposure() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            assertEquals(DngMetadata(744, 4.0, 1.85, 6.81), DngMetadata.read(tiff(order).array().inputStream()))
        }
    }

    @Test fun rejectsTruncatedDirectoriesAndIgnoresBadRationals() {
        val bytes = tiff().putInt(30, -1).putInt(76, 0).array()
        for (size in 0..57) assertNull(DngMetadata.read(bytes.inputStream(0, size)))
        assertEquals(DngMetadata(744, null, null, 6.81), DngMetadata.read(bytes.inputStream()))
        assertNull(DngMetadata.read(tiff().putInt(4, Int.MAX_VALUE).array().inputStream()))
    }

    @Test fun readingIsBoundedRegardlessOfFileSize() {
        val source = tiff().array().copyOf(1024 * 1024).inputStream()
        assertEquals(4.0, DngMetadata.read(source)?.seconds)
        assertEquals(896 * 1024, source.available())
    }

    @Test fun onlyRotatesIfPreviewIsStillInSensorCoordinates() {
        val sensor = Dimensions(800, 600)
        assertEquals(90, GalleryMetadata.missingRotation(90, sensor, 200, 150))
        assertEquals(270, GalleryMetadata.missingRotation(270, sensor, 200, 150))
        assertEquals(0, GalleryMetadata.missingRotation(270, sensor, 150, 200))
        assertEquals(0, GalleryMetadata.missingRotation(null, sensor, 200, 150))
        assertEquals(0, GalleryMetadata.missingRotation(90, sensor, 150, 150))
    }
}
