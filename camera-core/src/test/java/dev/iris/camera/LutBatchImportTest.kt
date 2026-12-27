package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LutBatchImportTest {
    private val lut1 = LutAsset("1", "Warm", "1_Warm.cube")
    private val lut2 = LutAsset("2", "Cool", "2_Cool.cube")

    @Test fun allSucceededProducesNoError() {
        assertNull(formatLutBatchError(LutBatchImportResult(listOf(lut1, lut2))))
    }

    @Test fun singleFailureReturnsDirectMessage() {
        val result = LutBatchImportResult(emptyList(), listOf("bad.cube: Invalid .cube at line 4"))
        assertEquals("bad.cube: Invalid .cube at line 4", formatLutBatchError(result))
    }

    @Test fun partialFailureKeepsCountsAndTruncatesLongList() {
        val failures = listOf("a.cube: bad", "b.cube: bad", "c.cube: bad", "d.cube: bad")
        val text = formatLutBatchError(LutBatchImportResult(listOf(lut1), failures))!!
        assertTrue(text.startsWith("Imported 1 LUT; 4 failed: "))
        assertTrue(text.contains("a.cube: bad; b.cube: bad; c.cube: bad (+1 more)"))
    }

    @Test fun allFailedPluralizesAndTruncates() {
        val failures = listOf("a.cube: bad", "b.cube: bad", "c.cube: bad", "d.cube: bad", "e.cube: bad")
        val text = formatLutBatchError(LutBatchImportResult(emptyList(), failures))!!
        assertTrue(text.startsWith("Failed to import 5 LUTs: "))
        assertTrue(text.contains("(+2 more)"))
    }
}
