package dev.iris.stab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class StabMathTest {
    @Test fun identityHomographyPreservesCorners() {
        val rot = FloatArray(9)
        Quat.IDENTITY.toRotMat3(rot)
        val gl = FloatArray(9)
        Mat3.buildUvHomography(rot, 0.72f, 1.28f, 0.5f, 0.5f, 1.0f, gl)
        assertTrue(Mat3.projectInside(gl, 0, 0.01f, 0.01f, 0f, 1f))
        assertTrue(Mat3.projectInside(gl, 0, 0.99f, 0.99f, 0f, 1f))
        assertFalse(Mat3.projectInside(gl, 0, 1.2f, 0.5f, 0f, 1f))
    }

    @Test fun slerpHalfwayProducesHalfAngle() {
        val q0 = Quat.IDENTITY
        val q1 = Quat.fromAxisAngle(0f, 0f, 1f, (PI / 2.0).toFloat())
        val mid = q0.slerp(q1, 0.5f)
        assertEquals((PI / 4.0).toFloat(), mid.angleRad(), 1e-3f)
    }

    @Test fun mapImuToSensorPreservesMagnitude() {
        val out = FloatArray(3)
        for (orient in listOf(0, 90, 180, 270)) {
            Quat.mapImuToSensor(1f, -2f, 3f, orient, out)
            val normSq = out[0] * out[0] + out[1] * out[1] + out[2] * out[2]
            assertEquals(14f, normSq, 1e-4f)
        }
    }

    @Test fun stabModeCyclesThroughAllModes() {
        assertEquals(StabMode.STANDARD, StabMode.OFF.next())
        assertEquals(StabMode.ACTION, StabMode.STANDARD.next())
        assertEquals(StabMode.HORIZON, StabMode.ACTION.next())
        assertEquals(StabMode.OFF, StabMode.HORIZON.next())
    }
}
