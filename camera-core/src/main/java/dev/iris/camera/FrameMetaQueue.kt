package dev.iris.camera

import kotlin.math.abs

/**
 * Lock-free ring buffer (capacity 32) mapping exact Camera2 SENSOR_TIMESTAMP to frame metadata.
 */
class FrameMetaQueue<T : Any> {
    companion object {
        private const val CAPACITY = 32
        private const val MASK = CAPACITY - 1
    }

    private val tsBuf = LongArray(CAPACITY)
    private val metaBuf = arrayOfNulls<Any>(CAPACITY)

    @Volatile
    private var writeSeq = 0L

    fun push(sensorTimestampNs: Long, meta: T) {
        if (sensorTimestampNs <= 0L) return
        val seq = writeSeq
        val idx = (seq and MASK.toLong()).toInt()
        tsBuf[idx] = sensorTimestampNs
        metaBuf[idx] = meta
        writeSeq = seq + 1L
    }

    @Suppress("UNCHECKED_CAST")
    fun match(sensorTimestampNs: Long, toleranceNs: Long = 2_000_000L): T? {
        val seq = writeSeq
        if (seq == 0L) return null
        val count = seq.coerceAtMost(CAPACITY.toLong()).toInt()
        val start = seq - count
        var bestMeta: Any? = null
        var bestDiff = Long.MAX_VALUE
        for (i in count - 1 downTo 0) {
            val idx = ((start + i) and MASK.toLong()).toInt()
            val t = tsBuf[idx]
            val m = metaBuf[idx] ?: continue
            val d = abs(t - sensorTimestampNs)
            if (d < bestDiff) {
                bestDiff = d
                bestMeta = m
                if (d == 0L) return m as T
            }
        }
        return if (bestDiff <= toleranceNs) bestMeta as T?
        else metaBuf[((seq - 1L) and MASK.toLong()).toInt()] as T?
    }

    fun clear() {
        writeSeq = 0L
    }
}
