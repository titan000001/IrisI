package dev.iris.camera

import org.junit.Assert.*
import org.junit.Test

class BurstCoordinatorTest {
    private val lens = LensCapabilityMap.group(listOf(CameraInfo("sensor", true,
        listOf(Dimensions(960, 540)), manual = ManualCapabilities(
            supportsManualSensor = true, isoRange = 50..1600, exposureTimeRangeNs = 1_000L..8_000_000_000L,
            aeCompensationRange = -6..6, aeCompensationStep = 1f / 3f)))).lenses.single()

    @Test fun limitedBurstsReserveOnlyRemainingSlotsAndStopAfterLastSave() {
        for (limit in BurstOptions.limits.filterNotNull()) for (step in BurstOptions.evSteps) {
            var state = CaptureStatus(mode = CaptureMode.RAW_BURST, bursting = true,
                burstLimit = limit, burstBracketEvStep = step)
            var pending = 0
            repeat(limit) {
                assertTrue(BurstCoordinator.needsMore(state))
                while (BurstCoordinator.canSubmit(state, pending, ManualControls())) pending++
                assertEquals(minOf(if (step == 0f) 3 else 1, limit - it), pending)
                pending--
                state = state.copy(burstFrameCount = it + 1)
            }
            assertEquals(0, pending)
            assertFalse(BurstCoordinator.needsMore(state))
            assertFalse(BurstCoordinator.canSubmit(state, pending, ManualControls()))
        }
    }

    @Test fun invalidatedBracketRequiresAnotherShutterPress() {
        val status = CaptureStatus(mode = CaptureMode.RAW_BURST, burstBracketEvStep = 1f)
        val noEv = lens.copy(manual = ManualCapabilities())
        val cancelled = requireNotNull(BurstCoordinator.rejectUnsupportedBracket(status, ManualControls(), noEv))
        assertFalse(cancelled.bursting || cancelled.inFlight)
        assertNotNull(cancelled.error)
        assertNull(BurstCoordinator.rejectUnsupportedBracket(cancelled, ManualControls(), noEv))
        assertNull(BurstCoordinator.rejectUnsupportedBracket(status, ManualControls(), lens))
        assertNull(BurstCoordinator.rejectUnsupportedBracket(status.copy(mode = CaptureMode.RAW_DNG), ManualControls(), noEv))
    }

    @Test fun unlimitedBurstStopsOnlyOnStopOrFailure() {
        val state = CaptureStatus(bursting = true, burstFrameCount = 500)
        assertTrue(BurstCoordinator.needsMore(state))
        assertTrue(BurstCoordinator.canSubmit(state, 2, ManualControls()))
        assertFalse(BurstCoordinator.canSubmit(state, 1, ManualControls(exposureTimeNs = 4_000_000_000L)))
        assertFalse(BurstCoordinator.needsMore(state.copy(bursting = false)))
        assertFalse(BurstCoordinator.canSubmit(state.copy(bursting = false), 0, ManualControls()))
    }

    @Test fun stateReportsRequestedBracketOrderAndRepetitions() {
        assertTrue(CameraState().burstBracketSequence.isEmpty())
        val state = CaptureStatus(burstLimit = 3, burstBracketEvStep = 2f)
        assertEquals(listOf(0f, -2f, 2f), CameraState(capture = state).burstBracketSequence)
        val five = listOf(0f, -2f, -1f, 1f, 2f)
        assertEquals(five, BurstOptions.sequence(5, 1f))
        assertEquals(five + five, BurstOptions.sequence(10, 1f))
    }

    @Test fun autoAddsRelativeThirdStopsAndClamps() {
        val base = ManualControls(evSteps = 1)
        val shots = BurstOptions.sequence(5, 1f).map { BurstCoordinator.bracket(base, it, lens) }
        assertEquals(listOf(1, -5, -2, 4, 6), shots.map { it.evSteps })
        assertFalse(shots.any { it.manualExposure })
        assertEquals(-6, BurstCoordinator.bracket(base, -4f, lens).evSteps)
        assertFalse(BurstCoordinator.supported(base, lens.copy(manual = ManualCapabilities())))
    }

    @Test fun roundsHalfStepsSymmetricallyAndValidatesChoices() {
        val coarse = lens.copy(manual = lens.manual.copy(aeCompensationStep = 2f / 3f))
        assertEquals(-2, BurstCoordinator.bracket(ManualControls(), -1f, coarse).evSteps)
        assertEquals(2, BurstCoordinator.bracket(ManualControls(), 1f, coarse).evSteps)
        assertThrows(IllegalArgumentException::class.java) { CameraIntent.SetBurstLimit(4) }
        assertThrows(IllegalArgumentException::class.java) { CameraIntent.SetBurstBracketEvStep(0.5f) }
    }

    @Test fun sensorOffsetsUseReportedShutterAndIsoAndRequireBothSamples() {
        val base = SeededExposure(200, 10_000_000L)
        assertNull(BurstCoordinator.sensorEv(null, base))
        assertNull(BurstCoordinator.sensorEv(base, null))
        assertEquals(2.0, BurstCoordinator.sensorEv(base, SeededExposure(400, 20_000_000L))!!, 1e-6)
        assertEquals(-2.0, BurstCoordinator.sensorEv(base, SeededExposure(200, 2_500_000L))!!, 1e-6)
    }

    @Test fun manualUsesBaseTimeAndFixedIsoAtBothSensorBounds() {
        val base = ManualControls(iso = 320, exposureTimeNs = 500_000_000L)
        val shots = BurstOptions.sequence(3, 2f).map { BurstCoordinator.bracket(base, it, lens) }
        assertEquals(listOf(500_000_000L, 125_000_000L, 2_000_000_000L), shots.map { it.exposureTimeNs })
        assertTrue(shots.all { it.iso == base.iso })
        assertEquals(8_000_000_000L, BurstCoordinator.bracket(base.copy(exposureTimeNs = 6_000_000_000L), 2f, lens).exposureTimeNs)
        assertEquals(1_000L, BurstCoordinator.bracket(base.copy(exposureTimeNs = 2_000L), -2f, lens).exposureTimeNs)
    }
}
