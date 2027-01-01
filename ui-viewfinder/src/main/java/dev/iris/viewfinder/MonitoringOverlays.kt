package dev.iris.viewfinder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.DeviceLevelState
import dev.iris.camera.FrameGuide
import dev.iris.camera.HistogramData
import dev.iris.camera.MonitoringSettings
import kotlin.math.abs

internal val FrameGuide.label get() = when (this) {
    FrameGuide.NONE -> "Off"
    FrameGuide.GRID_3X3 -> "Grid 3×3"
    FrameGuide.GRID_GOLDEN -> "Golden ratio"
    FrameGuide.CROSSHAIR -> "Crosshair"
    FrameGuide.RATIO_2_39 -> "2.39:1"
    FrameGuide.RATIO_16_9 -> "16:9"
    FrameGuide.RATIO_4_3 -> "4:3"
    FrameGuide.RATIO_1_1 -> "1:1"
}

private val FrameGuide.icon get() = when (this) {
    FrameGuide.GRID_GOLDEN -> IrisIcons.GoldenSpiral
    FrameGuide.CROSSHAIR -> IrisIcons.Crosshair
    FrameGuide.RATIO_2_39, FrameGuide.RATIO_16_9, FrameGuide.RATIO_4_3, FrameGuide.RATIO_1_1 -> IrisIcons.AspectRatio
    else -> IrisIcons.Grid3x3
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ToolTile(
    width: Dp, icon: ImageVector, label: String, active: Boolean,
    state: String = if (active) "On" else "Off",
    configure: (() -> Unit)? = null, toggle: () -> Unit,
) {
    val ink = if (active) AccentPrimary else TextPrimary
    Box(Modifier.width(width).heightIn(min = 52.dp).irisChoice(active)
        .combinedClickable(role = Role.Button, onClick = toggle, onLongClick = configure,
            onLongClickLabel = configure?.let { "Configure $label" })
        .semantics { stateDescription = state }, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, Modifier.size(18.dp).orientedIcon(), tint = ink)
            Text(label, style = ChipLabel.copy(fontSize = 10.sp), color = ink, maxLines = 1)
        }
        if (configure != null) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(4.dp).background(ink, CapsuleShape))
    }
}

@Composable
internal fun MonitoringToolbar(
    settings: MonitoringSettings,
    gpu: Boolean,
    levelAvailable: Boolean,
    lastGuide: FrameGuide,
    rememberGuide: (FrameGuide) -> Unit,
    send: (CameraIntent) -> Unit,
) {
    var selectThreshold by remember(gpu) { mutableStateOf(false) }
    var selectGuide by remember { mutableStateOf(false) }
    val guide = settings.frameGuide
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val count = 1 + (if (gpu) 3 else 0) + (if (levelAvailable) 1 else 0)
        val minimum = maxOf(48.dp, 36.dp * LocalDensity.current.fontScale)
        val width = ((maxWidth - 8.dp * (count - 1)) / count).coerceAtLeast(minimum)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (gpu) {
                ToolTile(width, IrisIcons.Histogram, "Histo", settings.showHistogram) {
                    send(CameraIntent.SetHistogram(!settings.showHistogram))
                }
                ToolTile(width, IrisIcons.Zebra, "Zebra", settings.showZebras,
                    if (settings.showZebras) "${settings.zebraThresholdIre} IRE" else "Off",
                    configure = { selectThreshold = true }) { send(CameraIntent.SetZebras(!settings.showZebras)) }
                ToolTile(width, IrisIcons.FocusPeaking, "Peak", settings.showFocusPeaking) {
                    send(CameraIntent.SetFocusPeaking(!settings.showFocusPeaking))
                }
            }
            if (levelAvailable) ToolTile(width, IrisIcons.Level, "Level", settings.showLeveler) {
                send(CameraIntent.SetLeveler(!settings.showLeveler))
            }
            ToolTile(width, guide.icon, "Guide", guide != FrameGuide.NONE, guide.label, { selectGuide = true }) {
                if (guide != FrameGuide.NONE) rememberGuide(guide)
                send(CameraIntent.SetFrameGuide(if (guide == FrameGuide.NONE) lastGuide else FrameGuide.NONE))
            }
        }
    }
    if (selectGuide) PickerDialog("Frame guide", { selectGuide = false }) {
        SessionChoices(FrameGuide.entries, guide, false, FrameGuide::label) {
            if (it != FrameGuide.NONE) rememberGuide(it)
            selectGuide = false
            send(CameraIntent.SetFrameGuide(it))
        }
    }
    if (selectThreshold) NumericDialSheet("Zebra threshold", 70..100, settings.zebraThresholdIre,
        " IRE", { selectThreshold = false }) { send(CameraIntent.SetZebraThreshold(it)) }
}

@Composable
internal fun NumericDialSheet(
    name: String, range: IntRange, initial: Int, unit: String, dismiss: () -> Unit, apply: (Int) -> Unit,
) {
    val labels = remember(range) { range.map { it.toString() } }
    var value by remember(initial, range) { mutableStateOf(initial.coerceIn(range)) }
    IrisModalBottomSheet(name, dismiss, footer = {
        IrisActionButton("APPLY $value$unit", modifier = Modifier.fillMaxWidth(), description = "Apply $name") {
            apply(value)
            dismiss()
        }
    }) {
        RotaryArcDial(name, labels, value - range.first, "$value$unit", filledTrack = true,
            centerBadge = { androidx.compose.material3.Text("$value", color = TextPrimary, style = DialReadout) }
        ) { value = it + range.first }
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
    val ink = TextPrimary.copy(alpha = 0.55f)
    val stroke = 0.85.dp.toPx()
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
            drawLine(AccentPrimary.copy(alpha = 0.58f), Offset(x, 0f), Offset(x, size.height), stroke)
            drawLine(AccentPrimary.copy(alpha = 0.58f), Offset(0f, y), Offset(size.width, y), stroke)
        }
    } else if (guide == FrameGuide.CROSSHAIR) {
        val arm = size.minDimension * 0.048f
        val gap = 7.dp.toPx()
        val mark = AccentPrimary.copy(alpha = 0.88f)
        drawLine(mark, Offset(center.x - arm, center.y), Offset(center.x - gap, center.y), stroke * 1.6f, StrokeCap.Round)
        drawLine(mark, Offset(center.x + gap, center.y), Offset(center.x + arm, center.y), stroke * 1.6f, StrokeCap.Round)
        drawLine(mark, Offset(center.x, center.y - arm), Offset(center.x, center.y - gap), stroke * 1.6f, StrokeCap.Round)
        drawLine(mark, Offset(center.x, center.y + gap), Offset(center.x, center.y + arm), stroke * 1.6f, StrokeCap.Round)
        drawCircle(mark, 2.dp.toPx(), center)
    }
    guide.bounds(size.width, size.height)?.let { box ->
        val mask = Color.Black.copy(alpha = 0.52f)
        drawRect(mask, size = Size(size.width, box.top))
        drawRect(mask, Offset(0f, box.bottom), Size(size.width, box.top))
        drawRect(mask, Offset(0f, box.top), Size(box.left, box.height))
        drawRect(mask, box.topRight, Size(box.left, box.height))
        drawRect(AccentPrimary.copy(alpha = 0.72f), box.topLeft, box.size, style = Stroke(stroke * 1.2f))
    }
}

private fun DrawScope.leveler(level: DeviceLevelState) {
    val arm = size.minDimension * 0.16f
    val color = if (level.isLevel) AccentPrimary else TextPrimary.copy(alpha = 0.85f)
    val horizon = center + Offset(0f, arm * (level.pitchDegrees / 30f).coerceIn(-1f, 1f))
    fun levelLine(a: Offset, b: Offset) {
        drawLine(Color.Black.copy(alpha = 0.55f), a, b, 3.dp.toPx(), StrokeCap.Round)
        drawLine(color, a, b, 1.6.dp.toPx(), StrokeCap.Round)
    }
    for (side in listOf(-1, 1)) {
        levelLine(center + Offset(side * arm * 1.08f, 0f), center + Offset(side * arm * 1.32f, 0f))
    }
    // Illuminated floating bubble
    if (level.isLevel) {
        drawCircle(AccentPrimary, 3.8.dp.toPx(), center)
    } else {
        drawCircle(color, 4.dp.toPx(), center, style = Stroke(1.3.dp.toPx()))
    }
    rotate(-level.rollDegrees, pivot = horizon) {
        levelLine(horizon - Offset(arm, 0f), horizon + Offset(arm, 0f))
        levelLine(horizon, horizon - Offset(0f, 6.dp.toPx()))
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
            .size(138.dp, 66.dp)
            .irisSurface(
                fill = ScrimHud,
                borderColor = BorderStrong,
                cornerRadius = RadiusControl,
                borderWidth = 1.dp,
            )
            .clip(ControlShape)
            .semantics { contentDescription = "RGB and luma histogram" }
            .padding(8.dp),
    ) {
        Canvas(Modifier.matchParentSize()) {
            for (i in 1..3) {
                val x = i * size.width / 4
                drawLine(BorderStrong.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, size.height), 0.7.dp.toPx())
            }
            fun trace(bins: List<Float>, color: Color, fill: Boolean = false) {
                if (bins.size < 2) return
                path.reset()
                bins.forEachIndexed { index, value ->
                    val x = size.width * index / bins.lastIndex
                    val y = size.height * (1f - value.coerceIn(0f, 1f))
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
                if (fill) {
                    path.lineTo(size.width, size.height)
                    path.lineTo(0f, size.height)
                    path.close()
                    drawPath(path, color.copy(alpha = 0.16f))
                }
            }
            trace(data.luma, TextPrimary, fill = true)
            trace(data.red, AccentRecord)
            trace(data.green, AccentPrimary)
            trace(data.blue, TextSecondary)
        }
    }
}
