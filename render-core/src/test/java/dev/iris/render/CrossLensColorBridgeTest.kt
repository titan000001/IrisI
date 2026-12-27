package dev.iris.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossLensColorBridgeTest {
    @Test fun defaultsToIdentityGainWithoutDeviceTrims() {
        val bridge = CrossLensColorBridge()
        val gain = bridge.stepFrame("any-lens")
        assertEquals(1.0f, gain[0], 1e-4f)
        assertEquals(1.0f, gain[1], 1e-4f)
        assertEquals(1.0f, gain[2], 1e-4f)
    }

    @Test fun cutMatchComputesClampedGainAndDecaysTowardIdentity() {
        val bridge = CrossLensColorBridge()
        bridge.onMeterRgbSample(0.5f, 0.5f, 0.5f)
        bridge.onPhysicalLensSwitch()
        bridge.onMeterRgbSample(0.25f, 0.5f, 1.0f) // raw ratios: 2.0 (clamped 1.38), 1.0, 0.5 (clamped 0.72)
        assertEquals(1.38f, bridge.cutMatchGain[0], 1e-3f)
        assertEquals(1.00f, bridge.cutMatchGain[1], 1e-3f)
        assertEquals(0.72f, bridge.cutMatchGain[2], 1e-3f)
        repeat(15) { bridge.stepFrame("lens") }
        assertTrue(kotlin.math.abs(bridge.cutMatchGain[0] - 1f) < 0.01f)
        assertTrue(kotlin.math.abs(bridge.cutMatchGain[2] - 1f) < 0.01f)
    }

    @Test fun appliesOptionalStaticTrim() {
        val bridge = CrossLensColorBridge(mapOf("uw" to floatArrayOf(1.02f, 0.99f, 1.01f)))
        val out = FloatArray(3)
        bridge.staticTrimFor("uw", out)
        assertEquals(1.02f, out[0], 1e-4f)
        assertEquals(0.99f, out[1], 1e-4f)
        assertEquals(1.01f, out[2], 1e-4f)
    }
}
