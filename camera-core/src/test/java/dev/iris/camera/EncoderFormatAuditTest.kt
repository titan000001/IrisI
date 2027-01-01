// SPDX-License-Identifier: GPL-3.0-or-later
package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderFormatAuditTest {
    @Test
    fun reportsDroppedLatencyAndRateControlSubstitution() {
        val requested = mapOf(
            "priority" to 0,
            "latency" to 2,
            "bitrate-mode" to 2,
            "bitrate" to 50_000_000,
            "color-standard" to 1,
            "color-transfer" to 3,
            "color-range" to 2,
        )
        val actual = mapOf(
            "priority" to 0,
            "bitrate-mode" to 1,
            "bitrate" to 50_000_000,
            "color-standard" to 1,
            "color-transfer" to 3,
            "color-range" to 2,
        )
        val mismatches = EncoderFormatAudit.diff(requested, actual)
        assertEquals(2, mismatches.size)
        assertEquals("latency(requested=2 actual=omitted), bitrate-mode(requested=2 actual=1)",
            EncoderFormatAudit.format(mismatches))
    }

    @Test
    fun reportsMatchedWhenAllRequestedKeysMatch() {
        val keys = mapOf("priority" to 0, "latency" to 2, "bitrate-mode" to 2)
        val mismatches = EncoderFormatAudit.diff(keys, keys)
        assertTrue(mismatches.isEmpty())
        assertEquals("matched", EncoderFormatAudit.format(mismatches))
    }
}
