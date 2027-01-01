package dev.iris.camera

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToLong

/** Every reserved slot stays outstanding until the writer publishes or drops that file. */
internal object BurstCoordinator {
    /** A lens or exposure change can invalidate a previously selected bracket. */
    fun rejectUnsupportedBracket(status: CaptureStatus, controls: ManualControls, lens: LensCapabilities): CaptureStatus? {
        if (status.mode != CaptureMode.RAW_BURST || status.burstBracketEvStep == 0f || supported(controls, lens)) return null
        return status.copy(burstBracketEvStep = 0f,
            error = "Bracketing unavailable with this exposure. Press again for a regular burst.")
    }

    fun canSubmit(status: CaptureStatus, outstanding: Int, controls: ManualControls): Boolean {
        if (!status.bursting) return false
        if (status.burstLimit?.let { status.burstFrameCount + outstanding >= it } == true) return false
        // Serialize brackets so a longer exposure or AE transition never overtakes a prior shot.
        val depth = if (status.burstBracketEvStep == 0f && (controls.exposureTimeNs ?: 0L) <= 100_000_000L) 3 else 1
        return outstanding < depth
    }

    fun needsMore(status: CaptureStatus) = status.bursting &&
        (status.burstLimit == null || status.burstFrameCount < status.burstLimit)

    fun supported(base: ManualControls, lens: LensCapabilities) =
        if (base.manualExposure) lens.supportsManualExposure else lens.supportsEv

    /** Relative sensor exposure from reported ISO and shutter only. Excludes post-RAW gain. */
    fun sensorEv(reference: SeededExposure?, shot: SeededExposure?): Double? {
        if (reference == null || shot == null) return null
        return log2((shot.iso.toDouble() * shot.exposureTimeNs) / (reference.iso.toDouble() * reference.exposureTimeNs))
    }

    /** Manual base includes both measured companion settings and explicit dial settings. */
    fun bracket(base: ManualControls, offset: Float, lens: LensCapabilities): ManualControls {
        if (base.manualExposure) {
            val ns = requireNotNull(base.exposureTimeNs) * 2.0.pow(offset.toDouble())
            return base.copy(exposureTimeNs = ns.roundToLong().coerceIn(requireNotNull(lens.exposureTimeRangeNs)))
        }
        // Round ties symmetrically so equal positive and negative offsets span the same stops.
        val steps = (abs(offset) / requireNotNull(lens.aeCompensationStep)).roundToLong()
        val range = requireNotNull(lens.aeCompensationRange)
        val target = base.evSteps + if (offset < 0f) -steps else steps
        return base.copy(evSteps = target.coerceIn(range.first.toLong(), range.last.toLong()).toInt())
    }
}
