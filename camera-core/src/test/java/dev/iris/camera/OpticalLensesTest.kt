package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Test

class OpticalLensesTest {
    private val preview = Dimensions(1600, 1200)
    private fun sensor(key: String, focal: Float, width: Float, facing: Facing = Facing.BACK) = CameraInfo(
        key, true, listOf(preview), facing = facing, focalLengthsMm = listOf(focal),
        activeArray = Dimensions((width * 400).toInt(), (width * 300).toInt()),
        sensorSizeMm = SensorSizeMm(width, width * .75f), rawSensorSupported = true,
    )
    private val wide = sensor("broad", 4f, 8f)
    private val ultrawide = sensor("pan", 1.5f, 6f)
    private val tele = sensor("folded", 10f, 4f)
    private val crop = sensor("detail", 4f, 4f)
    private val selfie = sensor("selfie", 4f, 4f, Facing.FRONT)
    private val fixtures = listOf(tele, crop, wide, ultrawide, selfie, selfie.copy(id = "selfie-bin"))
    private fun LensCapabilityMap.labels(all: Boolean = false, mode: CameraMode = CameraMode.PHOTO) =
        optics.pills(mode, all, null).map { it.label }

    @Test fun standaloneOemUsesRelativeAngleOfViewAndRetainsEveryPhysicalId() {
        val map = LensCapabilityMap.group(fixtures)
        assertEquals(wide.id, map.defaultLensKey())
        assertEquals(listOf("0.5×", "1×", "5×", "Front"), map.labels())
        assertEquals(fixtures.map { it.id }, map.labels(all = true))
        assertEquals(wide.id, map.optics.pills(CameraMode.PHOTO, false, null)[1].key)
        assertEquals(LensPill(crop.id, "1×", true), map.optics.pills(CameraMode.PHOTO, false, crop.id).single { it.selected })
    }

    @Test fun logicalMultiCameraPrioritizesParentMatchAndKeepsBothPhysicalAndZoomRoutes() {
        val children = fixtures.filter { it.facing == Facing.BACK }.map { it.copy(openable = false) }
        val logical = wide.copy(id = "main-pair", logical = true, children = children.map { it.id }.toSet(),
            zoomRatioRange = .25f..10f)
        val map = LensCapabilityMap.group(children + logical)
        assertEquals(wide.id, map.defaultLensKey())
        assertEquals(listOf("0.5×", "1×", "5×"), map.labels())
        assertEquals(children.map { it.id }, map.labels(all = true))
        assertTrue(map.lenses.all { it.routes.first() is LensRoute.LogicalPhysicalSurface })
        assertTrue(map.lenses.all { it.routes.last() is LensRoute.LogicalZoomRatio })
        assertEquals(LensRole(Facing.BACK, 5f, tele.id), map.optics.role(map.lenses.first()))
    }

    @Test fun zoomOnlyAndDirectChildAreSelectableWithoutDuplicatingTheParent() {
        val noCommon = tele.copy(sizes = listOf(Dimensions(800, 600)), openable = false)
        val parent = wide.copy(id = "parent", logical = true, children = setOf(wide.id, noCommon.id),
            zoomRatioRange = .25f..10f)
        val map = LensCapabilityMap.group(listOf(parent, wide, noCommon))
        assertEquals(listOf("1×", "5×"), map.labels())
        assertEquals(listOf(wide.id, noCommon.id), map.labels(all = true))
        assertTrue(map.lenses.last().routes.single() is LensRoute.LogicalZoomRatio)
    }

    @Test fun unavailableModesOnlyShowAdmittedLensesAndChooseSiblingWhenNecessary() {
        val all = LensCapabilityMap.group(fixtures)
        val map = all.copy(lenses = all.lenses.map { lens ->
            if (lens.key != crop.id) lens else lens.copy(lightPaintSizes = mapOf(lens.routes.first() to preview))
        })
        assertTrue(map.labels(mode = CameraMode.VIDEO).isEmpty())
        assertEquals(listOf("1×"), map.labels(mode = CameraMode.LIGHT_PAINT))
        assertEquals(listOf(crop.id), map.labels(true, CameraMode.LIGHT_PAINT))
        assertEquals(listOf("0.5×", "1×", "5×", "Front"), map.labels())
    }

    @Test fun missingMetadataNeverInventsZoomRatiosOrDropsExternalDevices() {
        val external = wide.copy(id = "USB", facing = Facing.EXTERNAL)
        val unknown = wide.copy(id = "opaque", focalLengthsMm = emptyList())
        val map = LensCapabilityMap.group(listOf(external, unknown, unknown.copy(id = "other")))
        assertEquals(listOf("Rear opaque", "Rear other", "External"), map.labels())
        assertEquals(3, map.labels(all = true).size)
        assertEquals(selfie.id, LensCapabilityMap.group(listOf(selfie)).defaultLensKey())
        assertTrue(LensCapabilityMap().labels().isEmpty())
    }

    @Test fun portableRolesUseNearestAngleAndRejectRecycledPhysicalKeys() {
        val map = LensCapabilityMap.group(fixtures)
        assertEquals(tele.id, map.optics.ranked(LensRole(Facing.BACK, 4.6f, wide.id)).first().key)
        assertEquals(crop.id, map.optics.ranked(LensRole(Facing.BACK, 1f, crop.id)).first().key)
        assertEquals(selfie.id, map.optics.ranked(LensRole(Facing.FRONT, 1f, wide.id)).first().key)
    }

    @Test fun anUnknownAngleCannotDisplaceANearbyKnownAngleUnlessExplicitlySelected() {
        val opaque = crop.copy(id = "opaque", focalLengthsMm = emptyList())
        val map = LensCapabilityMap.group(fixtures + opaque)
        assertEquals(tele.id, map.optics.ranked(LensRole(Facing.BACK, 4.6f)).first().key)
        assertEquals(opaque.id, map.optics.ranked(LensRole(Facing.BACK, 1f, opaque.id)).first().key)
    }

    @Test fun telemetryUpdatesReusePillsAndOnlyChangesEmitLogs() {
        val log = mutableListOf<String>()
        val cache = LensPillCache(log::add)
        val state = CameraState(map = LensCapabilityMap.group(fixtures), selectedKey = wide.id)
        val first = cache.get(state, false)
        val same = cache.get(state.copy(deviceLevel = DeviceLevelState(.1f, .2f, true)), false)
        assertSame(first, same)
        assertEquals(1, log.size)
        assertEquals(fixtures.size, cache.get(state, true).size)
        assertEquals(2, log.size)
    }
}
