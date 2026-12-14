package dev.iris.render

import org.junit.Assert.*
import org.junit.Test

class VfVideoGradeTest {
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
