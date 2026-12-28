package dev.iris.camera

import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.abs

/**
 * One camera producer (push/clear), any number of readers. Publish a timestamp and its
 * metadata as a single value so a wrap cannot pair a new timestamp with an old frame.
 */
class FrameMetaQueue<T : Any> {
    companion object {
        private const val CAPACITY = 32
        private const val MASK = CAPACITY - 1
    }

    private data class Entry<T>(val timestampNs: Long, val meta: T)
    private val entries = AtomicReferenceArray<Entry<T>?>(CAPACITY)

    @Volatile
    private var writeSeq = 0L

    fun push(sensorTimestampNs: Long, meta: T) {
        if (sensorTimestampNs <= 0L) return
        val seq = writeSeq
        val idx = (seq and MASK.toLong()).toInt()
        entries.set(idx, Entry(sensorTimestampNs, meta))
        writeSeq = seq + 1L
    }

    fun match(sensorTimestampNs: Long, toleranceNs: Long = 2_000_000L): T? {
        if (sensorTimestampNs <= 0L || toleranceNs < 0L) return null
        val seq = writeSeq
        if (seq == 0L) return null
        val count = seq.coerceAtMost(CAPACITY.toLong()).toInt()
        val start = seq - count
        var bestMeta: T? = null
        var bestDiff = Long.MAX_VALUE
        for (i in count - 1 downTo 0) {
            val idx = ((start + i) and MASK.toLong()).toInt()
            val entry = entries.get(idx) ?: continue
            val d = abs(entry.timestampNs - sensorTimestampNs)
            if (d <= toleranceNs && d < bestDiff) {
                bestDiff = d
                bestMeta = entry.meta
                if (d == 0L) return bestMeta
            }
        }
        return bestMeta
    }

    fun clear() {
        writeSeq = 0L
        for (i in 0 until CAPACITY) entries.set(i, null)
    }
}
