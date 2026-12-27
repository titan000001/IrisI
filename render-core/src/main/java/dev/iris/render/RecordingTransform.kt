package dev.iris.render

/** The player rotates the whole track after this pass. A quarter turn exchanges mirror axes. */
internal data class RecordingTransform(val turns: Int, val mirrorX: Boolean, val mirrorY: Boolean) {
    companion object {
        fun relative(sensor: Int, front: Boolean, device: Int, track: Int): RecordingTransform {
            val rotation = sensor + if (front) -device else device
            val swap = track % 180 != 0
            return RecordingTransform(Math.floorMod(rotation - track, 360) / 90, front && !swap, front && swap)
        }
    }
}

/** Preserve real elapsed time across device opens, even for a sensor with a private clock. */
internal class RecordingClock {
    private var correction: Long? = null
    fun resetProducer() { correction = null }
    fun pts(sourceNs: Long, nowNs: Long, lastNs: Long): Long {
        val offset = correction ?: (if (sourceNs <= lastNs || kotlin.math.abs(nowNs - sourceNs) > 500_000_000L)
            nowNs - sourceNs else 0L).also { correction = it }
        return maxOf(sourceNs + offset, lastNs + 1_000L)
    }
}
