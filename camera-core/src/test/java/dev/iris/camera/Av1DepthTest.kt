// SPDX-License-Identifier: GPL-3.0-or-later
package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Av1DepthTest {
    @Test
    fun parsesIsoBmffAv1CBitsPerComponent() {
        assertEquals(8, EncodedVideoInspection.av1Depth(byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x00)))
        assertEquals(10, EncodedVideoInspection.av1Depth(byteArrayOf(0x81.toByte(), 0x20, 0x40, 0x00)))
        assertEquals(12, EncodedVideoInspection.av1Depth(byteArrayOf(0x81.toByte(), 0x40, 0x60, 0x00)))
    }

    @Test
    fun rejectsMissingOrMalformedAv1Config() {
        assertNull(EncodedVideoInspection.av1Depth(null))
        assertNull(EncodedVideoInspection.av1Depth(byteArrayOf(0x81.toByte(), 0x00, 0x00)))
        assertNull(EncodedVideoInspection.av1Depth(byteArrayOf(0x00, 0x00, 0x40, 0x00)))
    }
}
