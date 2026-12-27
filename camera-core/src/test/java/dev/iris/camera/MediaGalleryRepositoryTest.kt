package dev.iris.camera

import android.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaGalleryRepositoryTest {
    @Test fun thumbnailPreservesAspectAndAvoidsUpscaling() {
        assertEquals(Dimensions(150, 200), GalleryMetadata.fit(3000, 4000, 200))
        assertEquals(Dimensions(200, 150), GalleryMetadata.fit(4000, 3000, 200))
        assertEquals(Dimensions(100, 80), GalleryMetadata.fit(100, 80, 200))
        assertEquals(Dimensions(1, 2), GalleryMetadata.fit(1, 1000, 2))
    }

    @Test fun decodeBudgetFitsSmallAndLargeHeaps() {
        for (heap in listOf(32L, 128L, 256L, 1024L)) {
            val bytes = heap shl 20
            val edge = GalleryMetadata.maxEdge(bytes)
            assertTrue(edge > 0)
            assertTrue(4L * edge * edge <= minOf(bytes / 12, 24L shl 20))
        }
    }

    @Test fun unknownMetadataIsNeverSynthesized() {
        assertNull(GalleryMetadata.size(0, 100))
        assertNull(GalleryMetadata.size(100, -1))
        assertNull(GalleryMetadata.rotation(ExifInterface.ORIENTATION_UNDEFINED))
        assertEquals("JPEG", GalleryMetadata.photo("file.jpg", 0, Double.NaN, 0.0, -1.0, 0))
        val carrier = EncoderTelemetry(Dimensions(640, 480), "video/hevc", null, ColorProfile.REC_709)
        assertEquals("HEVC", GalleryMetadata.video(carrier, null, null))
    }

    @Test fun reportsDngLongExposureAndJpegFraction() {
        assertEquals("DNG · ISO 90 · 4 s · ƒ/1.9 · 7.14 mm · 90°", GalleryMetadata.photo(
            "test.dng", 90, 3.99999, 1.9, 7.14, ExifInterface.ORIENTATION_ROTATE_90))
        assertEquals("JPEG · 1/250 s · 270°", GalleryMetadata.photo(
            "sample.jpeg", 0, .004, 0.0, 0.0, ExifInterface.ORIENTATION_ROTATE_270))
    }

    @Test fun summarizesActualCodecAndAudio() {
        val actual = EncoderTelemetry(Dimensions(120, 90), "video/hevc", null, ColorProfile.HLG_10BIT,
            bitDepth = 10, audioMime = "audio/mp4a-latm", channels = 2)
        assertEquals("HEVC · 10-bit · BT.2020 HLG · 24 fps · 3.42 s · AAC stereo",
            GalleryMetadata.video(actual, 3_420_001L, 24))
    }
}
