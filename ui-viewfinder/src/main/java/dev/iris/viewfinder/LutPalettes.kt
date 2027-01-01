package dev.iris.viewfinder

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.iris.camera.LutAsset
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Artwork for the bundled looks. Swatches are data, never selection or status chrome.
private val neutral = listOf(BgCanvas, TextSecondary, Color.White)

@Composable
internal fun lutPalette(lut: LutAsset?): List<Color> {
    if (lut == null) return neutral
    if (lut.id.startsWith("asset:")) return bundledLutPalettes[lut.name] ?: neutral
    val directory = LocalContext.current.filesDir
    return produceState(neutral, lut) {
        value = withContext(Dispatchers.IO) {
            val file = File(File(directory, "luts"), File(lut.path).name)
            try {
                // Sample five diagonal entries from the imported swatch data without loading the cube.
                file.useLines { lines ->
                    val colors = mutableListOf<Color>()
                    var stride = 0
                    var row = 0
                    val separator = Regex("\\s+")
                    for (line in lines) {
                        val fields = line.substringBefore('#').trim().split(separator)
                        if (fields.first() == "LUT_3D_SIZE") {
                            val size = fields.getOrNull(1)?.toIntOrNull() ?: break
                            if (size !in 2..256) break
                            stride = size * size * size - 1
                        }
                        if (stride == 0 || fields.size != 3 || fields[0].toFloatOrNull() == null) continue
                        if (row++ != stride * colors.size / 4) continue
                        val rgb = fields.map { it.toFloat().coerceIn(0f, 1f) }
                        colors.add(Color(rgb[0], rgb[1], rgb[2]))
                        if (colors.size == 5) break
                    }
                    colors.takeIf { it.size >= 2 } ?: neutral
                }
            } catch (_: java.io.IOException) { neutral }
              catch (_: IllegalArgumentException) { neutral }
        }
    }.value
}
