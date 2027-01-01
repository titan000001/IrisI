// SPDX-License-Identifier: GPL-3.0-or-later
package dev.iris.camera

/** Keeps muxed timestamps strictly monotonic and reports cadence gaps without failing a take. */
internal class TrackTiming {
    var lastUs = -1L
        private set
    var samples = 0L
        private set
    var regressions = 0L
        private set
    var droppedNegative = 0L
        private set
    var maxGapUs = 0L
        private set
    var gapsOver100Ms = 0L
        private set

    /** Returns true when a rebased sample can be written at [ptsUs]. */
    fun accept(ptsUs: Long): Boolean {
        if (ptsUs < 0) {
            droppedNegative++
            return false
        }
        if (lastUs >= 0) {
            if (ptsUs <= lastUs) {
                regressions++
                return false
            }
            val gap = ptsUs - lastUs
            if (gap > maxGapUs) maxGapUs = gap
            if (gap >= 100_000L) gapsOver100Ms++
        }
        lastUs = ptsUs
        samples++
        return true
    }

    fun summary(): String = "samples=$samples regressions=$regressions droppedNegative=$droppedNegative " +
        "maxGapMs=${maxGapUs / 1000.0} gapsOver100ms=$gapsOver100Ms"
}
