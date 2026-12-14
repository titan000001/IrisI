package dev.iris.viewfinder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.AudioLevel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val MeterText = TextStyle(Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
private val Overload = Color(0xFFFF5454)

private fun Float.dbLabel() = if (isFinite()) roundToInt().toString() else "−∞"
private fun Float.fraction() = if (isFinite()) (1f + this / 60f).coerceIn(0f, 1f) else 0f

/** RMS fill and a peak marker share a linear −60…0 dBFS scale. */
@Composable
internal fun AudioMeter(levels: List<AudioLevel>) {
    if (levels.isEmpty()) return
    val clipping = levels.any { it.peakDbfs >= -0.001f }
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(clipping) {
        if (clipping) held = true else if (held) {
            delay(800)
            held = false
        }
    }
    Row(Modifier.background(Color(0xCA000000), RoundedCornerShape(9.dp)).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            levels.forEachIndexed { index, level ->
                val channel = if (levels.size == 1) "M" else if (index == 0) "L" else "R"
                val peak = level.peakDbfs.dbLabel()
                val rms = level.rmsDbfs.dbLabel()
                Row(Modifier.semantics { contentDescription = "$channel peak $peak RMS $rms dBFS" },
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(channel, style = MeterText)
                    Canvas(Modifier.width(116.dp).height(7.dp)) {
                        drawRect(Color(0xFF363636))
                        val fill = level.rmsDbfs.fraction() * size.width
                        drawRect(Color(0xFF54D99F), size = Size(fill, size.height))
                        val threshold = size.width * 0.8f
                        if (fill > threshold) drawRect(Accent, Offset(threshold, 0f), Size(fill - threshold, size.height))
                        val stroke = 2.dp.toPx()
                        val marker = level.peakDbfs.fraction() * (size.width - stroke)
                        drawRect(if (level.peakDbfs > -3f) Overload else Color.White,
                            Offset(marker, 0f), Size(stroke, size.height))
                    }
                    BasicText(peak.padStart(4), style = MeterText)
                }
            }
        }
        BasicText(if (held) "CLIP" else "dBFS", style = MeterText.copy(color = if (held) Overload else Color.LightGray))
    }
}
