package dev.iris.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmoothZoomControllerTest {
    private val boundaries = listOf(2f)

    @Test fun landingOnABoundaryDoesNotOvershoot() {
        assertEquals(2f, zoomStep(1.9f, 1.95f, 2f, boundaries), 0f)
        assertEquals(1.93f, zoomStep(2.1f, 2f, 1.93f, boundaries), 0f)
    }

    @Test fun easedRampCannotReverseAfterSkippingAHandoffBand() {
        val up = zoomStep(1.9f, 1.96f, 3f, boundaries)
        assertTrue(up > 2.06f)
        assertEquals(up, zoomStep(up, 1.99f, 3f, boundaries), 0f)
        val down = zoomStep(2.1f, 2.04f, 1f, boundaries)
        assertTrue(down < 1.94f)
        assertEquals(down, zoomStep(down, 2.01f, 1f, boundaries), 0f)
    }
}
