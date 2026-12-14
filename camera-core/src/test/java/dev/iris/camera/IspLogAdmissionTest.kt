package dev.iris.camera

import org.junit.Assert.*
import org.junit.Test

class IspLogAdmissionTest {
    private fun channels(curve: FloatArray?) = List(3) { curve?.copyOf() }

    @Test fun missingOrIgnoredResponseCannotAuthorizeLog() {
        val admission = IspLogAdmission(64)
        assertThrows(IllegalStateException::class.java) { admission.beginRecording() }
        admission.observe(true, channels(null))
        assertFalse(admission.confirmed)
        admission.observe(true, channels(floatArrayOf(0f, 0f, 1f, 1f)))
        assertFalse(admission.confirmed)
        admission.observe(false, channels(admission.requestedCurve))
        assertFalse(admission.confirmed)
    }

    @Test fun allChannelsAndValidCurveRequired() {
        val admission = IspLogAdmission(64)
        admission.observe(true, listOf(admission.requestedCurve, null, admission.requestedCurve))
        assertFalse(admission.confirmed)
        for (bad in listOf(floatArrayOf(0f, 0f, Float.NaN, 1f),
            floatArrayOf(0f, 0f, 0f, 1f), floatArrayOf(0f, 0f, 1f))) {
            admission.observe(true, channels(bad))
            assertFalse(admission.confirmed)
        }
    }

    @Test fun resampledCurveMayMatchButAnyRecordingViolationIsLatched() {
        val admission = IspLogAdmission(64)
        admission.observe(true, channels(IrisLogTransfer.contrastCurve(128)))
        assertTrue(admission.confirmed)
        admission.beginRecording()
        admission.observe(true, channels(null))
        admission.observe(true, channels(admission.requestedCurve))
        assertTrue(admission.confirmed)
        assertTrue(admission.recordingViolation)
        admission.endRecording()
        admission.beginRecording()
        assertFalse(admission.recordingViolation)
    }

    @Test fun nonRecordingMismatchDoesNotPoisonFutureRecording() {
        val admission = IspLogAdmission(64)
        admission.observe(false, channels(null))
        admission.observe(true, channels(admission.requestedCurve))
        admission.beginRecording()
        admission.observe(true, channels(admission.requestedCurve))
        assertTrue(admission.endRecording())
        admission.observe(false, channels(null))
        assertFalse(admission.recordingViolation)
    }

    @Test fun staleIdleResponseCannotAuthorizeRecording() {
        var now = 0L
        val admission = IspLogAdmission(64) { now }
        admission.observe(true, channels(admission.requestedCurve))
        assertTrue(admission.confirmed)
        now = 2_000_000_001L
        assertFalse(admission.confirmed)
        assertThrows(IllegalStateException::class.java) { admission.beginRecording() }
        admission.observe(true, channels(admission.requestedCurve))
        admission.beginRecording()
    }

    @Test fun previewConfirmationWithoutRecordingResponsesCannotFinalizeLog() {
        val admission = IspLogAdmission(64)
        admission.observe(true, channels(admission.requestedCurve))
        admission.beginRecording()
        assertFalse(admission.endRecording())
        assertTrue(admission.recordingViolation)
        admission.observe(true, channels(admission.requestedCurve))
        assertTrue(admission.recordingViolation)
    }

    @Test fun stalledRecordingCannotFinalizeFromAnOldResponse() {
        var now = 0L
        val admission = IspLogAdmission(64) { now }
        admission.observe(true, channels(admission.requestedCurve))
        admission.beginRecording()
        now = 1_000_000_000L
        admission.observe(true, channels(admission.requestedCurve))
        now = 3_000_000_001L
        assertFalse(admission.endRecording())
    }

    @Test fun successfulVerdictIsIndependentOfLaterPreviewResponses() {
        val admission = IspLogAdmission(64)
        admission.observe(true, channels(admission.requestedCurve))
        admission.beginRecording()
        assertThrows(IllegalStateException::class.java) { admission.beginRecording() }
        admission.observe(true, channels(admission.requestedCurve))
        val verified = admission.endRecording()
        admission.observe(false, channels(null))
        assertTrue(verified)
        assertFalse(admission.recordingViolation)
        assertFalse(admission.endRecording())
    }

    @Test fun captureVerdictSurvivesMuxerDelayAndPostStopMismatch() {
        var now = 0L
        val admission = IspLogAdmission(64) { now }
        admission.observe(true, channels(admission.requestedCurve))
        admission.beginRecording()
        admission.observe(true, channels(admission.requestedCurve))
        val captureVerdict = admission.endRecording()
        now = 10_000_000_000L
        admission.observe(false, channels(null))
        assertTrue(captureVerdict)
        assertFalse(admission.recordingViolation)
    }
}
