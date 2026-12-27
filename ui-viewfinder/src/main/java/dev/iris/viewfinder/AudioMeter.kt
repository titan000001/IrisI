package dev.iris.viewfinder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.AudioLevel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private fun Float.dbLabel() = if (isFinite()) roundToInt().toString() else "−∞"
private fun Float.fraction() = if (isFinite()) (1f + this / 60f).coerceIn(0f, 1f) else 0f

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
    val textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 9.5.sp, lineHeight = 11.sp, color = Bench.Bone)
    Row(
        modifier = Modifier
            .background(Bench.Recessed)
            .border(0.75.dp, if (held) Bench.Vermilion else Bench.Hairline)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            levels.forEachIndexed { index, level ->
                val channel = if (levels.size == 1) "M" else if (index == 0) "L" else "R"
                val peak = level.peakDbfs.dbLabel()
                val rms = level.rmsDbfs.dbLabel()
                Row(
                    modifier = Modifier.semantics { contentDescription = "$channel peak $peak RMS $rms dBFS" },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(channel, style = textStyle)
                    Canvas(Modifier.width(120.dp).height(5.dp)) {
                        drawRect(Bench.Hairline)
                        val fill = level.rmsDbfs.fraction() * size.width
                        drawRect(Bench.SignalGreen, size = Size(fill, size.height))
                        val threshold = size.width * 0.8f
                        if (fill > threshold) drawRect(Bench.Brass, Offset(threshold, 0f), Size(fill - threshold, size.height))
                        val stroke = 2.dp.toPx()
                        val marker = level.peakDbfs.fraction() * (size.width - stroke)
                        drawRect(if (level.peakDbfs > -3f) Bench.Vermilion else Bench.Bone, Offset(marker, 0f), Size(stroke, size.height))
                    }
                    Text(peak.padStart(4), style = textStyle)
                }
            }
        }
        Text(if (held) "CLIP" else "dB", style = textStyle.copy(color = if (held) Bench.Vermilion else Bench.InkMuted))
    }
}
