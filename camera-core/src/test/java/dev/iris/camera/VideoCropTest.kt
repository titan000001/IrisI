package dev.iris.camera

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class VideoCropTest {
    @Test fun shaderDensityIsIsotropicAndCentered() {
        val sizes = listOf(Dimensions(4080,3072), Dimensions(1600,1200), Dimensions(1920,1080),
            Dimensions(3840,2160), Dimensions(2560,1920), Dimensions(1080,1920), Dimensions(701,701))
        for (input in sizes) for (output in sizes) {
            val crop = VideoCrop.center(input, output)
            assertTrue(crop.toString(), abs(crop.width / output.width - crop.height / output.height) < .01f)
            assertTrue(crop.uvX == 1f || crop.uvY == 1f)
            assertTrue(crop.left >= 0 && crop.top >= 0)
            assertEquals(input.width.toFloat(), crop.width + 2 * crop.left, .001f)
            assertEquals(input.height.toFloat(), crop.height + 2 * crop.top, .001f)
        }
    }

    @Test fun producerQuarterTurnsCannotSwapEncoderAxes() {
        val crop = VideoCrop.center(Dimensions(1600,1200), Dimensions(1920,1080))
        for (sign in listOf(-1f, 1f)) {
            val origin = if (sign < 0) 1f else 0f
            val m = floatArrayOf(0f,sign,0f,0f, sign,0f,0f,0f, 0f,0f,1f,0f, origin,origin,0f,1f)
            assertTrue(crop.composeCamera(m))
            assertEquals(1f, m[0], 0f)
            assertEquals(-.75f, m[5], 0f)
            assertEquals(0f, m[1], 0f)
            assertEquals(0f, m[4], 0f)
            assertEquals(0f, m[12], 0f)
            assertEquals(.875f, m[13], 0f)
        }
    }

    @Test fun producerFlipAndInsetFollowTheCrop() {
        val matrix = floatArrayOf(1f,0f,0f,0f, 0f,-.8f,0f,0f, 0f,0f,1f,0f, 0f,.9f,0f,1f)
        VideoCrop.center(Dimensions(1600,1200), Dimensions(1920,1080)).compose(matrix)
        assertEquals(-.6f, matrix[5], .00001f)
        assertEquals(.8f, matrix[13], .00001f)
        assertEquals(.5f, matrix[13] + .5f * matrix[5], .00001f)
    }
}
