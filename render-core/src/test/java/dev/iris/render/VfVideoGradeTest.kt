package dev.iris.render

import dev.iris.camera.ColorProfile
import org.junit.Assert.*
import org.junit.Test

class VfVideoGradeTest {
    @Test fun probeDistinguishesTheLiveTransfersAndIncludesAColorPatch() {
        val patches = ColorProfile.entries.associateWith(VfVideoGrade::referencePatches)
        assertEquals(3, patches.values.distinct().size)
        assertEquals(listOf(24, 24, 24), patches.getValue(ColorProfile.LOG).take(3))
        assertEquals(171, patches.getValue(ColorProfile.HLG_10BIT)[3])
        for (patch in patches.values) {
            assertEquals(12, patch.size)
            assertTrue(patch.all { it in 0..255 })
            assertTrue(patch[9] > patch[10] && patch[10] > patch[11])
        }
    }
    @Test fun sonyCodeValues() {
        for ((x, code) in listOf(0.0 to 95.0, .01125 to 171.2103, .18 to 420.0, .9 to 597.9)) {
            assertEquals(code, VfVideoGrade.sonySlog3(x) * 1023, .1)
        }
    }
    @Test fun hlgAnd709Breakpoints() {
        assertEquals(.5, VfVideoGrade.hlgOetf(1.0 / 12), .00001)
        assertEquals(.672358, VfVideoGrade.hlgOetf(.18), .00001)
        assertEquals(.045, VfVideoGrade.bt709Oetf(.01), .00001)
        assertEquals(.409008, VfVideoGrade.bt709Oetf(.18), .00001)
    }
    @Test fun gamutsPreserveNeutral() {
        for (m in listOf(VfVideoGrade.cine, VfVideoGrade.bt2020)) {
            for (row in m.asList().chunked(3)) assertEquals(1f, row.sum(), .00001f)
        }
    }
}
