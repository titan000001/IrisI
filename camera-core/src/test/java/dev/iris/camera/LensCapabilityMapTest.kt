package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LensCapabilityMapTest {
    private val common = Dimensions(1280, 720)
    private val other = Dimensions(1440, 1080)
    private val parent = CameraInfo(
        id = "rear/cluster", openable = true, sizes = listOf(common), logical = true,
        children = setOf("rear-wide", "folded/tele"), facing = Facing.BACK,
        orientation = 90, focalLengthsMm = listOf(4f), sensorSizeMm = SensorSizeMm(8f, 6f),
        activeArray = Dimensions(4000, 3000), rawSensorSupported = true,
        dynamicRangeProfiles = setOf(1L, 2L), zoomRatioRange = 0.5f..8f,
    )
    private val tele = CameraInfo(
        id = "folded/tele", openable = false, sizes = listOf(other, common),
        focalLengthsMm = listOf(9f), sensorSizeMm = SensorSizeMm(6f, 4.5f),
        activeArray = Dimensions(3200, 2400), facing = Facing.BACK,
    )

    private fun group(vararg cameras: CameraInfo) = LensCapabilityMap.group(cameras.toList())

    @Test fun standaloneIdsWithMatchingFocalLengthsStayDistinct() {
        val first = tele.copy(openable = true)
        val front = first.copy(id = "selfie", facing = Facing.FRONT)
        val second = first.copy(id = "external-back")
        val map = group(front, first, second)
        assertEquals(listOf(first.id, second.id, front.id), map.lenses.map { it.key })
        for (lens in map.lenses) {
            assertNull(lens.logicalId)
            assertNull(lens.physicalId)
            assertEquals(lens.key, (lens.routes.single() as LensRoute.DirectOpen).cameraId)
        }
    }

    @Test fun hiddenLensBindsParentAndOnlyCommonPhysicalSizes() {
        val map = group(parent, tele)
        val lens = map.lenses.single()
        assertEquals(parent.id, lens.logicalId)
        assertEquals(tele.id, lens.physicalId)
        assertEquals(tele.activeArray, map.activeArrays[tele.id])
        assertEquals(parent.activeArray, map.activeArrays[parent.id])
        assertFalse(lens.rawSensorSupported)
        assertTrue(lens.dynamicRangeProfiles.isEmpty())
        val physical = lens.routes.first() as LensRoute.LogicalPhysicalSurface
        assertEquals(parent.id, physical.cameraId)
        assertEquals(tele.id, physical.physicalId)
        assertEquals(listOf(common), physical.sizes)
        assertEquals(parent.orientation, physical.sensorOrientation)
        val zoom = lens.routes.last() as LensRoute.LogicalZoomRatio
        assertEquals(3f, zoom.ratio, 0.0001f)
    }

    @Test fun directlyOpenableChildGetsOneSelectorWithOrderedFallbacks() {
        val routes = group(parent, tele.copy(openable = true)).lenses.single().routes
        assertEquals(3, routes.size)
        assertTrue(routes[0] is LensRoute.DirectOpen)
        assertEquals(tele.id, routes[0].cameraId)
        assertTrue(routes[1] is LensRoute.LogicalPhysicalSurface)
        assertTrue(routes[2] is LensRoute.LogicalZoomRatio)
    }

    @Test fun noCommonSizeUsesLogicalPreviewAndOpticalEstimate() {
        val wide = tele.copy(id = "rear-wide", focalLengthsMm = listOf(1.5f), sizes = listOf(other))
        val map = group(parent, wide, tele)
        assertEquals(2, map.lenses.size)
        val route = map.lenses.single { it.key == wide.id }.routes.single() as LensRoute.LogicalZoomRatio
        assertEquals(0.5f, route.ratio, 0f)
        assertEquals(parent.sizes, route.sizes)
        assertEquals(parent.id, route.cameraId)
    }

    @Test fun multipleLogicalFocalLengthsNeedAnUnambiguousReference() {
        val logical = parent.copy(focalLengthsMm = listOf(1.5f, 4f, 9f))
        val reference = tele.copy(id = "rear-wide", sensorSizeMm = parent.sensorSizeMm,
            activeArray = parent.activeArray, focalLengthsMm = listOf(4f))
        assertTrue(group(logical, tele).lenses.single().routes.single() is LensRoute.LogicalPhysicalSurface)
        val routes = group(logical, reference, tele).lenses.single { it.key == tele.id }.routes
        assertEquals(3f, (routes.last() as LensRoute.LogicalZoomRatio).ratio, 0f)
    }

    @Test fun absentOrInadequateZoomMetadataNeverCreatesAClampedRatio() {
        val cases = listOf(parent.copy(zoomRatioRange = null), parent.copy(zoomRatioRange = 1f..2f),
            parent.copy(sensorSizeMm = null), parent.copy(focalLengthsMm = emptyList()))
        for (logical in cases) {
            val routes = group(logical, tele).lenses.single().routes
            assertTrue(routes.single() is LensRoute.LogicalPhysicalSurface)
        }
    }

    @Test fun inaccessibleChildrenRetainDirectParentCapabilities() {
        val hidden = tele.copy(sizes = emptyList(), focalLengthsMm = emptyList())
        for (map in listOf(group(parent), group(parent, hidden))) {
            val lens = map.lenses.single()
            assertEquals(parent.id, lens.logicalId)
            assertNull(lens.physicalId)
            assertTrue(lens.routes.single() is LensRoute.DirectOpen)
            assertTrue(lens.rawSensorSupported)
            assertEquals(parent.dynamicRangeProfiles, lens.dynamicRangeProfiles)
        }
    }

    @Test fun previewSizePreferenceUsesAdvertisedAspectAndDoesNotInventSizes() {
        val large = Dimensions(3840, 2160)
        val camera = tele.copy(openable = true, sizes = listOf(common, large, other, common))
        assertEquals(listOf(other, common, large), group(camera).lenses.single().routes.single().sizes)
        assertTrue(group(camera.copy(sizes = emptyList())).lenses.isEmpty())
    }
}
