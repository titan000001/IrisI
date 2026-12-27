package dev.iris.viewfinder

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.DeviceLevelState
import dev.iris.camera.FrameGuide
import dev.iris.camera.HistogramData
import dev.iris.camera.MonitoringSettings
import java.util.Locale
import kotlin.math.abs

private val FrameGuide.label get() = when (this) {
    FrameGuide.NONE -> "Off"
    FrameGuide.GRID_3X3 -> "3×3"
    FrameGuide.GRID_GOLDEN -> "φ"
    FrameGuide.CROSSHAIR -> "+"
    FrameGuide.RATIO_2_39 -> "2.39"
    FrameGuide.RATIO_16_9 -> "16:9"
    FrameGuide.RATIO_4_3 -> "4:3"
    FrameGuide.RATIO_1_1 -> "1:1"
}

@Composable
private fun RowScope.Tool(
    title: String,
    active: Boolean,
    label: String = title,
    action: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val fg by animateColorAsState(if (active) Bench.Brass else Bench.InkMuted, label = "toolFg")
    Box(
        modifier = Modifier
            .weight(1f)
            .pressScale(interaction)
            .semantics {
                contentDescription = title
                stateDescription = if (!active) "Off" else if (label == title) "On" else label
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = action,
            )
            .sizeIn(minHeight = 40.dp)
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.orientedIcon(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label.uppercase(Locale.ROOT),
                maxLines = 1,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = fg,
                    fontSize = 9.5.sp,
                    letterSpacing = 1.2.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                ),
            )
            Box(Modifier.size(3.5.dp).background(if (active) Bench.Brass else Color.Transparent, CircleShape))
        }
    }
}

@Composable
internal fun MonitoringToolbar(
    settings: MonitoringSettings,
    gpu: Boolean,
    levelAvailable: Boolean,
    send: (CameraIntent) -> Unit,
) {
    var selectThreshold by remember(settings.showZebras, gpu) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(Bench.Deck)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            if (gpu) {
                Tool("HIST", settings.showHistogram) { send(CameraIntent.SetHistogram(!settings.showHistogram)) }
                Tool("ZEBRA", settings.showZebras) { send(CameraIntent.SetZebras(!settings.showZebras)) }
                Tool("PEAK", settings.showFocusPeaking) { send(CameraIntent.SetFocusPeaking(!settings.showFocusPeaking)) }
            }
            if (levelAvailable) {
                Tool("LEVEL", settings.showLeveler) { send(CameraIntent.SetLeveler(!settings.showLeveler)) }
            }
            val guide = settings.frameGuide
            Tool("GUIDE", guide != FrameGuide.NONE, if (guide == FrameGuide.NONE) "GUIDE" else guide.label) {
                send(CameraIntent.SetFrameGuide(FrameGuide.entries[(guide.ordinal + 1) % FrameGuide.entries.size]))
            }
            if (gpu && settings.showZebras) {
                Tool("Zebra threshold", true, "${settings.zebraThresholdIre}") { selectThreshold = true }
            }
        }
        Hairline()
    }
    if (selectThreshold) PickerDialog("Zebra threshold", { selectThreshold = false }) {
        val ire = settings.zebraThresholdIre
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            IrisActionButton("−1", enabled = ire > 70, primary = false, description = "Lower threshold") {
                send(CameraIntent.SetZebraThreshold(ire - 1))
            }
            IrisActionButton("$ire IRE", primary = true, description = "Apply threshold") {
                selectThreshold = false
            }
            IrisActionButton("+1", enabled = ire < 100, primary = false, description = "Raise threshold") {
                send(CameraIntent.SetZebraThreshold(ire + 1))
            }
        }
        for (preset in 100 downTo 70 step 5) {
            Choice("$preset IRE", preset == ire) {
                send(CameraIntent.SetZebraThreshold(preset))
                selectThreshold = false
            }
        }
    }
}

internal fun FrameGuide.bounds(width: Float, height: Float): Rect? {
    val ratio = when (this) {
        FrameGuide.NONE, FrameGuide.GRID_3X3, FrameGuide.GRID_GOLDEN, FrameGuide.CROSSHAIR -> return null
        FrameGuide.RATIO_2_39 -> 2.39f
        FrameGuide.RATIO_16_9 -> 16f / 9
        FrameGuide.RATIO_4_3 -> 4f / 3
        FrameGuide.RATIO_1_1 -> 1f
    }
    val aspect = if (height > width) 1f / ratio else ratio
    val w = minOf(width, height * aspect)
    val h = minOf(height, width / aspect)
    return Rect(Offset((width - w) / 2, (height - h) / 2), Size(w, h))
}

private fun DrawScope.frameGuide(guide: FrameGuide) {
    val ink = Bench.Bone.copy(alpha = 0.55f)
    val stroke = 0.7.dp.toPx()
    if (guide == FrameGuide.GRID_3X3) {
        for (i in 1..2) {
            val x = size.width * i / 3
            val y = size.height * i / 3
            drawLine(ink, Offset(x, 0f), Offset(x, size.height), stroke)
            drawLine(ink, Offset(0f, y), Offset(size.width, y), stroke)
        }
    } else if (guide == FrameGuide.GRID_GOLDEN) {
        for (f in listOf(0.382f, 0.618f)) {
            val x = size.width * f
            val y = size.height * f
            drawLine(ink, Offset(x, 0f), Offset(x, size.height), stroke)
            drawLine(ink, Offset(0f, y), Offset(size.width, y), stroke)
        }
    } else if (guide == FrameGuide.CROSSHAIR) {
        val arm = size.minDimension * 0.045f
        val gap = 7.dp.toPx()
        val mark = Bench.Bone.copy(alpha = 0.85f)
        drawLine(mark, Offset(center.x - arm, center.y), Offset(center.x - gap, center.y), stroke * 1.4f)
        drawLine(mark, Offset(center.x + gap, center.y), Offset(center.x + arm, center.y), stroke * 1.4f)
        drawLine(mark, Offset(center.x, center.y - arm), Offset(center.x, center.y - gap), stroke * 1.4f)
        drawLine(mark, Offset(center.x, center.y + gap), Offset(center.x, center.y + arm), stroke * 1.4f)
    }
    guide.bounds(size.width, size.height)?.let { box ->
        val mask = Color.Black.copy(alpha = 0.52f)
        drawRect(mask, size = Size(size.width, box.top))
        drawRect(mask, Offset(0f, box.bottom), Size(size.width, box.top))
        drawRect(mask, Offset(0f, box.top), Size(box.left, box.height))
        drawRect(mask, box.topRight, Size(box.left, box.height))
        drawRect(ink, box.topLeft, box.size, style = Stroke(stroke))
    }
}

private fun DrawScope.leveler(level: DeviceLevelState) {
    val arm = size.minDimension * 0.16f
    val color = if (level.isLevel) Bench.Brass else Bench.Bone.copy(alpha = 0.85f)
    val horizon = center + Offset(0f, arm * (level.pitchDegrees / 30f).coerceIn(-1f, 1f))
    fun line(a: Offset, b: Offset) {
        drawLine(Color.Black.copy(alpha = 0.65f), a, b, 2.5.dp.toPx())
        drawLine(color, a, b, 1.1.dp.toPx())
    }
    for (side in listOf(-1, 1)) {
        line(center + Offset(side * arm * 1.08f, 0f), center + Offset(side * arm * 1.32f, 0f))
    }
    drawCircle(color, 3.5.dp.toPx(), style = Stroke(1.1.dp.toPx()))
    rotate(-level.rollDegrees, pivot = horizon) {
        line(horizon - Offset(arm, 0f), horizon + Offset(arm, 0f))
        line(horizon, horizon - Offset(0f, 6.dp.toPx()))
    }
}

internal fun DeviceLevelState.relativeTo(rotation: Int): DeviceLevelState {
    val roll = (rollDegrees + rotation + 540f) % 360f - 180f
    return copy(rollDegrees = roll, isLevel = abs(roll) <= 1f && abs(pitchDegrees) <= 1f)
}

@Composable
internal fun MonitoringOverlays(settings: MonitoringSettings, level: DeviceLevelState?, rotation: Int, modifier: Modifier) {
    Canvas(modifier) {
        frameGuide(settings.frameGuide)
        if (settings.showLeveler && level != null) rotate(rotation.toFloat()) { leveler(level.relativeTo(rotation)) }
    }
}

@Composable
internal fun LiveHistogram(data: HistogramData, modifier: Modifier) {
    val path = remember { Path() }
    Box(
        modifier = modifier
            .size(132.dp, 62.dp)
            .background(Color(0xC8050506))
            .border(0.75.dp, Bench.HairlineStrong)
            .semantics { contentDescription = "RGB and luma histogram" }
            .padding(6.dp),
    ) {
        Canvas(Modifier.matchParentSize()) {
            for (i in 1..3) {
                val x = i * size.width / 4
                drawLine(Color(0x30EAE6DC), Offset(x, 0f), Offset(x, size.height), 0.6.dp.toPx())
            }
            fun trace(bins: List<Float>, color: Color, fill: Boolean = false) {
                if (bins.size < 2) return
                path.reset()
                bins.forEachIndexed { index, value ->
                    val x = size.width * index / bins.lastIndex
                    val y = size.height * (1f - value.coerceIn(0f, 1f))
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(0.95.dp.toPx()))
                if (fill) {
                    path.lineTo(size.width, size.height)
                    path.lineTo(0f, size.height)
                    path.close()
                    drawPath(path, color.copy(alpha = 0.14f))
                }
            }
            trace(data.luma, Bench.Bone, fill = true)
            trace(data.red, Color(0xFFE85645))
            trace(data.green, Bench.SignalGreen)
            trace(data.blue, Color(0xFF6B9DE8))
        }
    }
}
