package dev.iris.render

import org.junit.Assert.assertEquals
import org.junit.Test

class BuiltInCinemaLutsTest {
    @Test fun builtInCinemaLooksAreValidAndDistinct() {
        val sample = 0xff6e7f90.toInt()
        val outputs = BuiltInCinemaLuts.assets.map { asset ->
            val cube = requireNotNull(BuiltInCinemaLuts.load(asset.path))
            assertEquals(33, cube.size)
            cube.apply(sample)
        }
        assertEquals(3, outputs.distinct().size)
    }
}
