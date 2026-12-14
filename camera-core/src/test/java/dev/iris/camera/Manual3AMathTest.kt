package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Manual3AMathTest {
    private val sensor = Dimensions(4000, 3000)
    private val preview = PreviewSpec(Dimensions(800, 600), 0, Facing.BACK)
    private val supported = ManualCapabilities(
        supportsManualSensor = true, isoRange = 50..800, exposureTimeRangeNs = 1000L..500_000_000L,
        minFocusDistance = 6f, supportsManualFocus = true, supportsManualWb = true,
        aeCompensationRange = -6..6, aeCompensationStep = 1f / 3, maxAeRegions = 1, maxAfRegions = 1,
        supportsAeLock = true, supportsAfLock = true,
    )
    private fun lens(manual: ManualCapabilities = supported) = LensCapabilityMap.group(listOf(
        CameraInfo("rear", true, listOf(preview.size), activeArray = sensor, manual = manual)
    )).lenses.single()

    private val latest = CaptureTelemetry(iso = 225, exposureTimeNs = 12_345_678L)
    private val tap = MeteringPoint(0.25f, 0.5f, preview.size, 0)

    @Test fun kelvinChangesRedBlueRatioMonotonicallyWithFiniteGains() {
        var previous = 0f
        for (kelvin in WhiteBalance.KELVIN step 50) {
            val (r, g, g2, b) = Manual3AMath.gains(WhiteBalance(kelvin))
            assertTrue(r / b > previous)
            previous = r / b
            assertEquals(g, g2, 0f)
            assertTrue(listOf(r, g, b).all { it in 1f..3f })
        }
        assertEquals(RggbGains(1f, 1f, 1f, 1f), Manual3AMath.gains(WhiteBalance(5500)))
    }

    @Test fun tintChangesBothGreensRelativeToRedAndBlueAndInputsAreBounded() {
        val green = Manual3AMath.gains(WhiteBalance(5500, -100))
        val magenta = Manual3AMath.gains(WhiteBalance(5500, 100))
        assertTrue(green.greenEven > green.red && green.greenOdd > green.blue)
        assertTrue(magenta.greenEven < magenta.red && magenta.greenOdd < magenta.blue)
        assertEquals(Manual3AMath.gains(WhiteBalance(2000, -100)), Manual3AMath.gains(WhiteBalance(-1, -101)))
        assertEquals(Manual3AMath.gains(WhiteBalance(10000, 100)), Manual3AMath.gains(WhiteBalance(15000, 101)))
    }

    @Test fun bothAutoKeepsAeAndManualSeedsOnlyItsMissingPartner() {
        assertNull(Manual3AMath.seed(ManualControls(), latest, lens()))
        assertEquals(SeededExposure(320, 12_345_678L),
            Manual3AMath.seed(ManualControls(iso = 320), latest, lens()))
        assertEquals(SeededExposure(225, 80_000L),
            Manual3AMath.seed(ManualControls(exposureTimeNs = 80_000L), latest, lens()))
        assertEquals(SeededExposure(100, 80_000L),
            Manual3AMath.seed(ManualControls(100, 80_000L), null, lens()))
    }

    @Test fun missingOrInvalidMeasurementsNeverInventASeed() {
        for (frame in listOf(null, CaptureTelemetry(), CaptureTelemetry(0, -1L))) {
            assertNull(Manual3AMath.seed(ManualControls(iso = 150), frame, lens()))
            assertNull(Manual3AMath.seed(ManualControls(exposureTimeNs = 3000L), frame, lens()))
        }
    }

    @Test fun seedClampsBothManualAndMeasuredValuesToNewLens() {
        val frame = CaptureTelemetry(1200, 8_000_000_000L)
        assertEquals(SeededExposure(50, 500_000_000L), Manual3AMath.seed(ManualControls(1), frame, lens()))
        assertEquals(SeededExposure(800, 1000L), Manual3AMath.seed(ManualControls(null, 1L), frame, lens()))
    }

    @Test fun missingOrInconsistentRangesRestoreAutomaticExposure() {
        for (limits in listOf(supported.copy(supportsManualSensor = false), supported.copy(isoRange = null),
            supported.copy(exposureTimeRangeNs = null), supported.copy(exposureTimeRangeNs = 10L..5L),
            supported.copy(isoRange = 0..500))) {
            val controls = ManualControls(700, 3000L)
            assertEquals(ManualControls(), Manual3AMath.clamp(controls, lens(limits)))
            assertNull(Manual3AMath.seed(controls, latest, lens(limits)))
        }
    }

    @Test fun clampHandlesExposureFocusEvAndWhiteBalanceAndReleasesConflictingLocks() {
        val controls = ManualControls(1600, 55L, 7f, WhiteBalance(12000, -180), 10, true, true, tap)
        assertEquals(ManualControls(800, 1000L, 6f, WhiteBalance(10000, -100), 6, meteringPoint = tap),
            Manual3AMath.clamp(controls, lens()))
        assertEquals(ManualControls(), Manual3AMath.clamp(controls, lens(ManualCapabilities())))
        assertEquals(ManualControls(focusDistance = 0f, evSteps = -6),
            Manual3AMath.clamp(ManualControls(focusDistance = -1f, evSteps = -12), lens()))
    }

    @Test fun fixedFocusMissingMetadataAndInvalidDistancesRestoreAf() {
        val focus = ManualControls(focusDistance = 4f)
        for (min in listOf(0f, null, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertNull(Manual3AMath.clamp(focus, lens(supported.copy(minFocusDistance = min))).focusDistance)
        }
        assertNull(Manual3AMath.clamp(focus.copy(focusDistance = Float.NaN), lens()).focusDistance)
    }

    @Test fun autoModeKeepsAvailableLocksAndOneSupportedMeteringRegion() {
        val controls = ManualControls(aeLocked = true, afLocked = true, meteringPoint = tap)
        assertEquals(controls, Manual3AMath.clamp(controls, lens(supported.copy(maxAfRegions = 0))))
        assertEquals(controls, Manual3AMath.clamp(controls, lens(supported.copy(maxAeRegions = 0))))
        assertEquals(ManualControls(), Manual3AMath.clamp(controls, lens(ManualCapabilities())))
        assertNull(Manual3AMath.clamp(controls.copy(meteringPoint = tap.copy(y = Float.NaN)), lens()).meteringPoint)
    }

    @Test fun rearRotationAndFrontMirrorInvertPreviewTransform() {
        val portrait = tap.copy(viewSize = Dimensions(600, 800))
        assertEquals(MeteringArea(850, 1350, 300), Manual3AMath.area(tap, preview, sensor, 1f))
        assertEquals(MeteringArea(2850, 1350, 300), Manual3AMath.area(tap, preview.copy(sensorOrientation = 180), sensor, 1f))
        val rotated = preview.copy(sensorOrientation = 90)
        assertEquals(MeteringArea(1850, 2100, 300), Manual3AMath.area(portrait, rotated, sensor, 1f))
        assertEquals(MeteringArea(1850, 600, 300), Manual3AMath.area(portrait, preview.copy(sensorOrientation = 270), sensor, 1f))
        assertEquals(MeteringArea(1850, 600, 300), Manual3AMath.area(portrait, rotated.copy(facing = Facing.FRONT), sensor, 1f))
        val landscape = tap.copy(displayRotation = 90)
        assertEquals(MeteringArea(850, 1350, 300), Manual3AMath.area(landscape, rotated, sensor, 1f))
        assertEquals(MeteringArea(850, 1350, 300), Manual3AMath.area(landscape, rotated.copy(facing = Facing.FRONT), sensor, 1f))
    }

    @Test fun aspectFitRejectsBarsAndMapsActualPictureEdges() {
        val tall = tap.copy(viewSize = Dimensions(800, 1200))
        val wide = tap.copy(viewSize = Dimensions(1600, 600))
        assertNull(Manual3AMath.area(tall.copy(y = 0.24f), preview, sensor, 1f))
        assertNull(Manual3AMath.area(wide.copy(x = 0.76f), preview, sensor, 1f))
        assertEquals(MeteringArea(850, 0, 300), Manual3AMath.area(tall.copy(y = 0.25f), preview, sensor, 1f))
        assertEquals(MeteringArea(0, 1350, 300), Manual3AMath.area(wide, preview, sensor, 1f))
    }

    @Test fun zoomAndStreamAspectBoundTheWholeRegionInsideVisibleSensorCrop() {
        val stream = preview.copy(size = Dimensions(1600, 900))
        val corner = tap.copy(viewSize = stream.size, x = 1f, y = 1f)
        val fallback = preview.copy(outputSize = stream.size)
        assertEquals(Manual3AMath.area(corner, stream, sensor, 1f), Manual3AMath.area(corner, fallback, sensor, 1f))
        assertEquals(MeteringArea(3775, 2400, 225), Manual3AMath.area(corner, stream, sensor, 1f))
        assertEquals(MeteringArea(2888, 1950, 112), Manual3AMath.area(corner, stream, sensor, 2f))
        assertEquals(MeteringArea(1425, 1425, 150), Manual3AMath.area(tap, preview, sensor, 2f))
        assertEquals(Manual3AMath.area(tap, preview, sensor, 1f), Manual3AMath.area(tap, preview, sensor, 0.5f))
    }

    @Test fun invalidGeometryOrUnknownOrientationCannotCreateARegion() {
        assertNull(Manual3AMath.area(tap.copy(x = 1.01f), preview, sensor, 1f))
        assertNull(Manual3AMath.area(tap.copy(y = Float.NaN), preview, sensor, 1f))
        assertNull(Manual3AMath.area(tap.copy(displayRotation = 45), preview, sensor, 1f))
        assertNull(Manual3AMath.area(tap, preview.copy(sensorOrientation = null), sensor, 1f))
        assertNull(Manual3AMath.area(tap, preview, Dimensions(0, 10), 1f))
        assertNull(Manual3AMath.area(tap, preview, sensor, Float.NaN))
        assertNull(Manual3AMath.area(tap, preview, sensor, 0f))
        assertEquals(MeteringArea(0, 0, 1), Manual3AMath.area(tap, preview, Dimensions(1, 1), 10f))
    }
}
