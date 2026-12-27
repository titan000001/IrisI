package dev.iris.camera

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** DngCreator can place EXIF tags directly in IFD0, where platform ExifInterface misses them.
 * Only inspect the header. Never allocate based on a tag or follow offsets into the RAW plane. */
internal data class DngMetadata(
    val iso: Int? = null,
    val seconds: Double? = null,
    val aperture: Double? = null,
    val focalMm: Double? = null,
) {
    companion object {
        fun read(input: InputStream): DngMetadata? {
            val header = ByteArray(128 * 1024)
            var size = 0
            while (size < header.size) {
                val n = input.read(header, size, header.size - size)
                if (n <= 0) break
                size += n
            }
            if (size < 10) return null
            val bytes = ByteBuffer.wrap(header, 0, size)
            fun short(at: Int) = bytes.getShort(at).toInt() and 0xffff
            fun unsigned(at: Int) = bytes.getInt(at).toLong() and 0xffffffffL
            bytes.order(when (short(0)) {
                0x4949 -> ByteOrder.LITTLE_ENDIAN
                0x4d4d -> ByteOrder.BIG_ENDIAN
                else -> return null
            })
            if (short(2) != 42) return null
            val ifd = bytes.getInt(4).takeIf { it in 8..size - 2 } ?: return null
            val count = short(ifd)
            if (count > (size - ifd - 2) / 12) return null
            var metadata = DngMetadata()
            repeat(count) { i ->
                val entry = ifd + 2 + 12 * i
                if (bytes.getInt(entry + 4) != 1) return@repeat
                val tag = short(entry)
                val type = short(entry + 2)
                if (tag == 0x8827 && type == 3) {
                    metadata = metadata.copy(iso = short(entry + 8).takeIf { it > 0 })
                } else if (type == 5) {
                    val at = bytes.getInt(entry + 8)
                    if (at !in 8..size - 8) return@repeat
                    val divisor = unsigned(at + 4).takeIf { it > 0 } ?: return@repeat
                    val value = unsigned(at).toDouble() / divisor
                    if (value <= 0) return@repeat
                    metadata = when (tag) {
                        0x829a -> metadata.copy(seconds = value)
                        0x829d -> metadata.copy(aperture = value)
                        0x920a -> metadata.copy(focalMm = value)
                        else -> metadata
                    }
                }
            }
            return metadata
        }
    }
}
