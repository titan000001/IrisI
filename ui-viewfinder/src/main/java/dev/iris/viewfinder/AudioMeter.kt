package dev.iris.viewfinder

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.CornerRadius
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
    val textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 9.5.sp, lineHeight = 11.sp, color = IrisPalette.Ink)
    Row(
        modifier = Modifier
            .padding(vertical = 3.dp)
            .luminousGlow(IrisPalette.Coral, enabled = held, radius = 8.dp, cornerRadius = 16.dp, alpha = 0.5f)
            .embossedSurface(
                fill = IrisPalette.GlassFill,
                borderColor = if (held) IrisPalette.Coral else IrisPalette.Border,
                glowAccent = if (held) IrisPalette.Coral else null,
                cornerRadius = 16.dp,
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            levels.forEachIndexed { index, level ->
                val channel = if (levels.size == 1) "M" else if (index == 0) "L" else "R"
                val peak = level.peakDbfs.dbLabel()
                val rms = level.rmsDbfs.dbLabel()
                Row(
                    modifier = Modifier.semantics { contentDescription = "$channel peak $peak RMS $rms dBFS" },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(channel, style = textStyle.copy(color = IrisPalette.InkMuted))
                    Canvas(Modifier.width(124.dp).height(6.dp)) {
                        val cr = CornerRadius(size.height / 2f, size.height / 2f)
                        drawRoundRect(IrisPalette.Recessed, cornerRadius = cr)
                        val fill = level.rmsDbfs.fraction() * size.width
                        if (fill > 0f) {
                            drawRoundRect(IrisPalette.Cyan, size = Size(fill, size.height), cornerRadius = cr)
                        }
                        val threshold = size.width * 0.8f
                        if (fill > threshold) {
                            drawRoundRect(IrisPalette.Amber, Offset(threshold, 0f), Size(fill - threshold, size.height), cornerRadius = cr)
                        }
                        val stroke = 2.5.dp.toPx()
                        val marker = level.peakDbfs.fraction() * (size.width - stroke)
                        drawRoundRect(
                            if (level.peakDbfs > -3f) IrisPalette.Coral else IrisPalette.Ink,
                            Offset(marker, 0f),
                            Size(stroke, size.height),
                            cornerRadius = cr,
                        )
                    }
                    Text(peak.padStart(4), style = textStyle)
                }
            }
        }
        Text(if (held) "CLIP" else "dB", style = textStyle.copy(color = if (held) IrisPalette.Coral else IrisPalette.InkMuted))
    }
}
