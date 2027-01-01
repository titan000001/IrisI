// SPDX-License-Identifier: GPL-3.0-or-later
package dev.iris.camera

/** Pure-Kotlin diff between requested MediaCodec configure keys and negotiated output MediaFormat values. */
internal object EncoderFormatAudit {
    data class Mismatch(val key: String, val requested: Int, val actual: Int?) {
        override fun toString(): String = "$key(requested=$requested actual=${actual ?: "omitted"})"
    }

    val auditedKeys: List<String> = listOf(
        "priority",
        "latency",
        "bitrate-mode",
        "bitrate",
        "color-standard",
        "color-transfer",
        "color-range",
    )

    fun diff(requested: Map<String, Int>, actual: Map<String, Int>): List<Mismatch> =
        auditedKeys.mapNotNull { key ->
            val wanted = requested[key] ?: return@mapNotNull null
            val got = actual[key]
            if (got == wanted) null else Mismatch(key, wanted, got)
        }

    fun format(mismatches: List<Mismatch>): String =
        if (mismatches.isEmpty()) "matched"
        else mismatches.joinToString(separator = ", ")
}
