package dev.iris.render

import dev.iris.camera.HistogramData
import dev.iris.camera.LightPaintBlendMode
import java.nio.ByteBuffer

internal object MonitoringMath {
    const val BINS = 64
    const val ADD_SCALE = 1f / 32f

    fun zebraThreshold(ire: Int) = ire.coerceIn(70, 100) / 100f

    fun blend(previous: Float, value: Float, mode: LightPaintBlendMode) = when (mode) {
        LightPaintBlendMode.LIGHTEN -> maxOf(previous, value)
        LightPaintBlendMode.ADDITIVE -> (previous + value * ADD_SCALE).coerceIn(0f, 1f)
    }

    /** Rec.709 luma in code space. Use one peak for all channels to preserve their relative heights. */
    fun histogram(rgba: ByteBuffer): HistogramData {
        val channels = Array(4) { IntArray(BINS) }
        while (rgba.remaining() >= 4) {
            val red = rgba.get().toInt() and 255
            val green = rgba.get().toInt() and 255
            val blue = rgba.get().toInt() and 255
            rgba.get()
            val y = (2126 * red + 7152 * green + 722 * blue + 5000) / 10000
            channels[0][y shr 2]++
            channels[1][red shr 2]++
            channels[2][green shr 2]++
            channels[3][blue shr 2]++
        }
        val peak = channels.maxOf { it.max() }.coerceAtLeast(1).toFloat()
        fun normalized(i: Int) = channels[i].map { it / peak }
        return HistogramData(normalized(0), normalized(1), normalized(2), normalized(3))
    }
}

/** Select at most one frame for each elapsed interval. Losing preview frames must never
 * insert duplicates in the movie or shift all future deadlines by a camera period. */
internal class IntervalClock(intervalMs: Long, private val fps: Int) {
    private val period = intervalMs * 1_000_000L
    private var nextNs = 0L

    init { require(period > 0 && fps > 0) }

    fun due(timestampNs: Long): Boolean {
        if (nextNs == 0L) nextNs = timestampNs
        if (timestampNs < nextNs) return false
        nextNs += (1 + (timestampNs - nextNs) / period) * period
        return true
    }

    fun ptsNs(index: Long) = 1_000_000_000L + index * 1_000_000_000L / fps
}
