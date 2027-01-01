package dev.iris.render

/** Compare intervals, never absolute timestamps: the two clocks can have different origins. */
internal class PreviewPacing(private val targetFps: Int? = null) {
    // A gap of at least 1.5 frame periods is closer to two frames than one.
    private val lateNs = targetFps?.takeIf { it > 0 }?.let { 1_500_000_000L / it } ?: Long.MAX_VALUE
    private val gapBins = LongArray(501)
    var lateSwaps = 0L
        private set
    var lateSources = 0L
        private set
    private var startupGap = 0L

    // Millisecond buckets saturate at 500 ms. The maximum remains exact.
    fun percentileMs(percent: Int): Int {
        require(percent in 1..100)
        if (swaps < 2) return 0
        var remaining = ((swaps - 1) * percent + 99) / 100
        for (ms in gapBins.indices) {
            remaining -= gapBins[ms]
            if (remaining <= 0L) return ms
        }
        return gapBins.lastIndex
    }
    private var previousSource = 0L
    private var previousSwap = 0L
    private var started = false
    private var firstSwap = 0L
    private var swaps = 0L
    val swapFps: Double get() = if (swaps < 2 || previousSwap <= firstSwap) 0.0
        else (swaps - 1) * 1e9 / (previousSwap - firstSwap)
    var maxSourceGapNs = 0L
        private set
    var maxSwapGapNs = 0L
        private set
    var maxAddedDelayNs = 0L
        private set

    fun swapped(source: Long, swap: Long) {
        if (swaps++ == 0L) firstSwap = swap
        if (started) {
            val inputGap = source - previousSource
            val outputGap = swap - previousSwap
            if (swaps == 1L) {
                startupGap = outputGap
            } else {
                gapBins[((outputGap + 500_000L) / 1_000_000L).coerceIn(0L, 500L).toInt()]++
                if (inputGap >= lateNs) lateSources++
                if (outputGap >= lateNs) lateSwaps++
            }
            maxSourceGapNs = maxOf(maxSourceGapNs, inputGap)
            maxSwapGapNs = maxOf(maxSwapGapNs, outputGap)
            maxAddedDelayNs = maxOf(maxAddedDelayNs, outputGap - inputGap)
        }
        previousSource = source
        previousSwap = swap
        started = true
    }

    fun clearWindow() {
        swaps = 0L
        startupGap = 0L
        lateSwaps = 0L
        lateSources = 0L
        gapBins.fill(0)
        // Preserve the last swap to catch hitches across the reporting boundary.
        maxSourceGapNs = 0L
        maxSwapGapNs = 0L
        maxAddedDelayNs = 0L
    }

    override fun toString() = "maxSourceGapMs=${maxSourceGapNs / 1e6} maxSwapGapMs=${maxSwapGapNs / 1e6} " +
        "maxAddedDelayMs=${maxAddedDelayNs / 1e6} startGapMs=${startupGap / 1e6} " +
        "intervals=${(swaps - 1).coerceAtLeast(0)} p95Ms=${percentileMs(95)} p99Ms=${percentileMs(99)} " +
        "targetFps=$targetFps lateSwaps=$lateSwaps lateSources=$lateSources"
}
