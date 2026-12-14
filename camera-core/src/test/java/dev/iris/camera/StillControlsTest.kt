package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StillControlsTest {
    private val size = Dimensions(800, 600)
    private val shared = ManualCapabilities(supportsManualSensor = true, isoRange = 80..800,
        exposureTimeRangeNs = 200L..900_000_000L)
    private val sensor = shared.copy(isoRange = 50..6400, exposureTimeRangeNs = 100L..12_345_678_900L,
        supportsManualFocus = true, minFocusDistance = 5f, supportsManualWb = true,
        colorTemperatureRange = 2856..9103, aeCompensationRange = -6..6, aeCompensationStep = 0.5f)

    private fun route(parent: ManualCapabilities, zoom: Boolean = false): LensCapabilities {
        val map = LensCapabilityMap.group(listOf(
            CameraInfo("parent", true, listOf(size), logical = true, children = setOf("child"), manual = parent),
            CameraInfo("child", false, listOf(size), manual = sensor),
        ))
        val lens = map.lenses.single()
        val route = if (zoom) LensRoute.LogicalZoomRatio("parent", listOf(size), 90, 1f) else lens.routes.first()
        return lens.forRoute(route, map)
    }

    @Test fun onlyBoundOutputsWithOverridesExposeTheFullSensorRange() {
        val parent = shared.copy(physicalIso = true, physicalExposure = true)
        val bound = route(parent)
        assertEquals(sensor.isoRange, bound.isoRange)
        assertEquals(sensor.exposureTimeRangeNs!!.last, bound.detents.shutterNs.last())
        assertEquals(shared.exposureTimeRangeNs, route(shared).exposureTimeRangeNs)
        val zoom = route(parent, zoom = true)
        assertEquals(shared.isoRange, zoom.isoRange)
        assertEquals(shared.exposureTimeRangeNs, zoom.exposureTimeRangeNs)
    }

    @Test fun previewBudgetDoesNotChangeStillExposure() {
        val lens = route(shared.copy(physicalExposure = true))
        val controls = Manual3AMath.clamp(ManualControls(iso = 100, exposureTimeNs = Long.MAX_VALUE), lens)
        val pair = requireNotNull(Manual3AMath.seed(controls, null, lens))
        assertEquals(20_000_000L, Manual3AMath.previewTime(pair.exposureTimeNs, 20_000_000L, lens.exposureTimeRangeNs!!))
        assertEquals(12_345_678_900L, pair.exposureTimeNs)
        assertEquals(pair.exposureTimeNs, controls.exposureTimeNs)
    }

    @Test fun fineScalesRespectReportedEndpointsAndSpacing() {
        val ticks = route(sensor).detents
        assertEquals(0f, ticks.focus.first(), 0f)
        assertEquals(5f, ticks.focus.last(), 0f)
        assertTrue(ticks.focus[1] < ticks.focus.last() - ticks.focus[ticks.focus.lastIndex - 1])
        assertEquals(2856, ticks.kelvin.first())
        assertEquals(9103, ticks.kelvin.last())
        assertEquals(50, ticks.kelvin[2] - ticks.kelvin[1])
        assertEquals((-6..6).toList(), ticks.ev)
        assertTrue(route(shared).detents.focus.isEmpty())
    }
}
