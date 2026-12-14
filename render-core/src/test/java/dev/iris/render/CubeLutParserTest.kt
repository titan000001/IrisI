package dev.iris.render

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CubeLutParserTest {
    private val header = "TITLE \"Warm look\"\nLUT_3D_SIZE 17 # red first\n"
    private val data = "0 1 .2\n".repeat(17 * 17 * 17)
    private fun parse(text: String) = CubeLutParser.parse(text.reader())

    @Test fun allSupportedSizes() {
        for (n in listOf(17, 33, 65)) {
            val cube = parse("LUT_3D_SIZE $n\n" + "0 1 2e-1\n".repeat(n*n*n))
            assertEquals(n, cube.size)
            assertEquals(0xff00ff33.toInt(), cube.apply(-1))
        }
    }

    @Test fun domainAndTrilinearOrder() {
        val cube = parse(buildString {
            append(header + "DOMAIN_MIN -1 0 0\nDOMAIN_MAX 1 1 2\n")
            for (b in 0..16) for (g in 0..16) for (r in 0..16) appendLine(listOf(r/16f, g/16f, b/16f).joinToString(" "))
        })
        assertEquals(0xff905b40.toInt(), cube.apply(0x215b80))
        assertEquals(0xffffff80.toInt(), cube.apply(-1))
    }

    @Test fun rejectsMalformedOrAmbiguousTables() {
        for (text in listOf("", header, header+header+data, header+"DOMAIN_MAX 0 1 1\n"+data,
            "LUT_3D_SIZE 16\n"+data, header+data+"1 1 1", header+data.drop(7), header+"LUT_1D_SIZE 17\n"+data,
            header+"1e99 0 0\n"+data.drop(7), header+"NaN 0 0\n"+data.drop(7), header+"1 2 3 4\n"+data.drop(7))) {
            assertThrows(IllegalArgumentException::class.java) { parse(text) }
        }
    }

    @Test fun bundledLooksAreValidAndDistinct() {
        val samples = listOf("Classic Film", "Slide Chrome", "2012 Digital").map {
            File("src/main/assets/luts/$it.cube").reader().use(CubeLutParser::parse).apply(0xff426798.toInt())
        }
        assertEquals(3, samples.distinct().size)
    }
}
