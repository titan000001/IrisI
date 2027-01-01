package dev.iris.viewfinder

import dev.iris.camera.CameraMode
import dev.iris.camera.CameraState
import dev.iris.camera.FrameGuide
import dev.iris.camera.LookSettings
import dev.iris.camera.LutAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CreativeControlsTest {
    @Test fun guidesFitBothOrientationsAndStayCentered() {
        val ratios = mapOf(FrameGuide.RATIO_2_39 to 2.39f, FrameGuide.RATIO_2_35 to 2.35f,
            FrameGuide.RATIO_1_85 to 1.85f, FrameGuide.RATIO_16_9 to 16f / 9,
            FrameGuide.RATIO_4_3 to 4f / 3, FrameGuide.RATIO_1_1 to 1f)
        for ((guide, ratio) in ratios) for ((width, height) in listOf(480f to 360f, 360f to 480f)) {
            val bounds = requireNotNull(guide.bounds(width, height))
            assertEquals(if (width > height) ratio else 1 / ratio, bounds.width / bounds.height, .0001f)
            assertEquals(width / 2, bounds.center.x, .001f)
            assertEquals(height / 2, bounds.center.y, .001f)
            assertTrue(bounds.left >= 0f && bounds.top >= 0f)
            assertTrue(bounds.left == 0f || bounds.top == 0f)
        }
        val vertical = requireNotNull(FrameGuide.RATIO_9_16.bounds(480f, 360f))
        assertEquals(9f / 16, vertical.width / vertical.height, .0001f)
        assertEquals(240f, vertical.center.x, .001f)
        assertEquals(180f, vertical.center.y, .001f)
        assertNull(FrameGuide.NONE.bounds(480f, 360f))
        assertNull(FrameGuide.GRID_3X3.bounds(480f, 360f))
        assertNull(FrameGuide.GRID_DIAGONAL.bounds(480f, 360f))
    }

    @Test fun customBitratePreservesPrecisionAndRejectsOutOfRange() {
        val limits = 10_000_000..100_000_000
        assertEquals(10_000_001, "10.000001".toBitrate(limits))
        assertEquals(45_500_000, "45,5".toBitrate(limits))
        assertNull("9.99".toBitrate(limits))
        assertNull("100.000001".toBitrate(limits))
        assertNull("1E100".toBitrate(limits))
        assertNull("".toBitrate(limits))
    }

    @Test fun sliderToBitrateSnapsAndClampsToEncoderRange() {
        val limits = 1..120_000_000
        assertEquals(1, sliderToBitrate(-5f, limits))
        assertEquals(50_000_000, sliderToBitrate(50.3f, limits))
        assertEquals(51_000_000, sliderToBitrate(50.6f, limits))
        assertEquals(120_000_000, sliderToBitrate(200f, limits))
    }

    @Test fun creativeModesNeverBakeThePreviousLook() {
        val look = LookSettings(LutAsset("asset", "Test", "test.cube"), lutBakeIn = true)
        for (mode in listOf(CameraMode.TIMELAPSE, CameraMode.LIGHT_PAINT)) {
            assertTrue(mode.creative)
            assertFalse(CameraState(looks = look, mode = mode).canBake())
        }
    }
}
