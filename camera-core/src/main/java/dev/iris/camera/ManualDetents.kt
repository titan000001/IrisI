package dev.iris.camera

import kotlin.math.expm1
import kotlin.math.roundToLong

/** Nominal photographic thirds, with the exact hardware limits kept as the two end stops. */
class ManualDetents private constructor(
    val iso: List<Int> = emptyList(),
    val shutterNs: List<Long> = emptyList(),
    val focus: List<Float> = emptyList(),
    val kelvin: List<Int> = emptyList(),
    val tint: List<Int> = emptyList(),
    val ev: List<Int> = emptyList(),
) {
    companion object {
        internal val EMPTY = ManualDetents()

        internal fun from(lens: LensCapabilities): ManualDetents = with(lens) {
            // Older HALs expose only manual RGB gains. Their Kelvin/tint scale is the
            // input domain of the existing gain conversion, not a reported CCT range.
            val cct = manual.colorTemperatureRange
            val temperature = cct ?: WhiteBalance.KELVIN
            val maximum = minFocusDistance?.takeIf { supportsManualFocus && it.isFinite() && it > 0f }
            ManualDetents(
                iso = if (supportsManualExposure) isoRange?.let(::isoStops).orEmpty() else emptyList(),
                shutterNs = if (supportsManualExposure) exposureTimeRangeNs?.let(::shutterStops).orEmpty() else emptyList(),
                focus = maximum?.let { limit ->
                    (0..160).map { (limit * (expm1(4.0 * it / 160) / expm1(4.0))).toFloat() }.distinct()
                }.orEmpty(),
                kelvin = if (supportsManualWb) buildList {
                    add(temperature.first)
                    addAll(temperature.filter { it % 50 == 0 })
                    add(temperature.last)
                }.distinct() else emptyList(),
                tint = if (supportsManualWb) (if (cct == null) WhiteBalance.TINT else -50..50).toList() else emptyList(),
                ev = if (supportsEv) requireNotNull(aeCompensationRange).toList() else emptyList(),
            )
        }

        internal fun isoStops(range: IntRange): List<Int> {
            if (range.isEmpty() || range.first <= 0) return emptyList()
            val stops = sortedSetOf(range.first, range.last)
            var scale = 0.01
            while (100 * scale <= range.last) {
                for (value in thirds) {
                    val stop = (value * scale).roundToLong()
                    if (stop in range.first.toLong()..range.last.toLong()) stops.add(stop.toInt())
                }
                scale *= 10
            }
            return stops.toList()
        }

        internal fun shutterStops(range: LongRange): List<Long> {
            if (range.isEmpty() || range.first <= 0L) return emptyList()
            val stops = sortedSetOf(range.first, range.last)
            // Reciprocal shutter denominators and whole seconds follow different rounding conventions.
            fun include(ns: Double) { ns.roundToLong().takeIf { it in range }?.let(stops::add) }
            for (d in listOf(1.3, 1.6, 2.0, 2.5, 3.2, 4.0, 5.0, 6.0, 8.0, 10.0, 13.0, 15.0,
                20.0, 25.0, 30.0, 40.0, 50.0, 60.0, 80.0)) include(1e9 / d)
            var scale = 1.0
            while (scale * 100 <= 1e9 / range.first) {
                for (d in thirds) include(1e9 / (scale * d))
                scale *= 10
            }
            var second = 1e9
            while (second <= range.last) {
                for (s in listOf(1.0, 1.3, 1.6, 2.0, 2.5, 3.2, 4.0, 5.0, 6.0, 8.0)) include(second * s)
                second *= 10
            }
            return stops.toList()
        }

        private val thirds = listOf(100, 125, 160, 200, 250, 320, 400, 500, 640, 800)
    }
}
