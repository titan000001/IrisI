package dev.iris.camera

/** A rotation may swap the axes. No rescaling is permitted. */
internal object VideoOutputGeometry {
    fun matches(expected: Dimensions, actual: Dimensions): Boolean =
        expected.width > 0 && expected.height > 0 && (expected == actual ||
            expected.width == actual.height && expected.height == actual.width)
}
