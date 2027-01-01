package dev.iris.render

import dev.iris.camera.HistogramData
import dev.iris.camera.LightPaintBlendMode
import java.nio.ByteBuffer

internal object MonitoringMath {
    const val BINS = 64
    const val SCOPE_COLUMNS = 32
    const val SCOPE_ROWS = 16
    const val ADD_SCALE = 1f / 32f

    fun zebraThreshold(ire: Int) = ire.coerceIn(70, 100) / 100f

    fun blend(previous: Float, value: Float, mode: LightPaintBlendMode) = when (mode) {
        LightPaintBlendMode.LIGHTEN -> maxOf(previous, value)
        LightPaintBlendMode.ADDITIVE -> (previous + value * ADD_SCALE).coerceIn(0f, 1f)
    }

    /** Rec.709 luma in code space. Use one peak for all channels to preserve their relative heights. */
    fun histogram(rgba: ByteBuffer, width: Int = 0, height: Int = 0, includeScopes: Boolean = false): HistogramData {
        val channels = Array(4) { IntArray(BINS) }
        val gridSize = SCOPE_COLUMNS * SCOPE_ROWS
        val wave = if (includeScopes && width > 0 && height > 0) IntArray(gridSize) else null
        val parR = if (wave != null) IntArray(gridSize) else null
        val parG = if (wave != null) IntArray(gridSize) else null
        val parB = if (wave != null) IntArray(gridSize) else null
        var index = 0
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
            if (wave != null) {
                val x = index % width
                val col = (x * SCOPE_COLUMNS) / width
                wave[(y shr 4) * SCOPE_COLUMNS + col]++
                parR!![(red shr 4) * SCOPE_COLUMNS + col]++
                parG!![(green shr 4) * SCOPE_COLUMNS + col]++
                parB!![(blue shr 4) * SCOPE_COLUMNS + col]++
            }
            index++
        }
        val peak = channels.maxOf { it.max() }.coerceAtLeast(1).toFloat()
        fun normalized(i: Int) = channels[i].map { it / peak }
        if (wave == null) {
            return HistogramData(normalized(0), normalized(1), normalized(2), normalized(3))
        }
        val wPeak = wave.max().coerceAtLeast(1).toFloat()
        val pPeak = maxOf(parR!!.max(), parG!!.max(), parB!!.max()).coerceAtLeast(1).toFloat()
        return HistogramData(
            luma = normalized(0),
            red = normalized(1),
            green = normalized(2),
            blue = normalized(3),
            scopeColumns = SCOPE_COLUMNS,
            scopeRows = SCOPE_ROWS,
            waveform = wave.map { (it / wPeak).coerceIn(0f, 1f) },
            paradeR = parR.map { (it / pPeak).coerceIn(0f, 1f) },
            paradeG = parG.map { (it / pPeak).coerceIn(0f, 1f) },
            paradeB = parB.map { (it / pPeak).coerceIn(0f, 1f) },
        )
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
