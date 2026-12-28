package dev.iris.viewfinder

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.iris.camera.CameraIntent
import dev.iris.camera.DeviceLevelState
import dev.iris.camera.FrameGuide
import dev.iris.camera.HistogramData
import dev.iris.camera.MonitoringSettings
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

private val FrameGuide.icon get() = when (this) {
    FrameGuide.GRID_GOLDEN -> IrisIcons.GoldenSpiral
    FrameGuide.CROSSHAIR -> IrisIcons.Crosshair
    FrameGuide.RATIO_2_39, FrameGuide.RATIO_16_9, FrameGuide.RATIO_4_3, FrameGuide.RATIO_1_1 -> IrisIcons.AspectRatio
    else -> IrisIcons.Grid3x3
}

/**
 * Floating Luminous HUD toolbar using organic squircle chips with 2.1–2.2dp rounded vector icons.
 */
@Composable
internal fun MonitoringToolbar(
    settings: MonitoringSettings,
    gpu: Boolean,
    levelAvailable: Boolean,
    send: (CameraIntent) -> Unit,
) {
    var selectThreshold by remember(settings.showZebras, gpu) { mutableStateOf(false) }
    var selectGuide by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (gpu) {
            SquircleHudButton(
                icon = IrisIcons.Histogram,
                description = "HIST",
                active = settings.showHistogram,
                accent = IrisPalette.Cyan,
                stateLabel = if (settings.showHistogram) "On" else "Off",
                size = 42.dp,
            ) { send(CameraIntent.SetHistogram(!settings.showHistogram)) }

            SquircleHudButton(
                icon = IrisIcons.Zebra,
                description = "ZEBRA",
                active = settings.showZebras,
                accent = IrisPalette.Amber,
                badge = if (settings.showZebras) "${settings.zebraThresholdIre}" else null,
                stateLabel = if (settings.showZebras) "${settings.zebraThresholdIre} IRE" else "Off",
                size = 42.dp,
            ) { send(CameraIntent.SetZebras(!settings.showZebras)) }

            if (settings.showZebras) {
                SquircleHudButton(
                    icon = IrisIcons.EvBadge,
                    description = "Zebra threshold",
                    active = true,
                    accent = IrisPalette.Amber,
                    badge = "IRE",
                    size = 42.dp,
                ) { selectThreshold = true }
            }

            SquircleHudButton(
                icon = IrisIcons.FocusPeaking,
                description = "PEAK",
                active = settings.showFocusPeaking,
                accent = IrisPalette.Cyan,
                stateLabel = if (settings.showFocusPeaking) "On" else "Off",
                size = 42.dp,
            ) { send(CameraIntent.SetFocusPeaking(!settings.showFocusPeaking)) }
        }
        if (levelAvailable) {
            SquircleHudButton(
                icon = IrisIcons.Level,
                description = "LEVEL",
                active = settings.showLeveler,
                accent = IrisPalette.Cyan,
                stateLabel = if (settings.showLeveler) "On" else "Off",
                size = 42.dp,
            ) { send(CameraIntent.SetLeveler(!settings.showLeveler)) }
        }
        val guide = settings.frameGuide
        SquircleHudButton(
            icon = guide.icon,
            description = "GUIDE",
            active = guide != FrameGuide.NONE,
            accent = IrisPalette.Violet,
            badge = if (guide != FrameGuide.NONE) guide.label else null,
            stateLabel = if (guide == FrameGuide.NONE) "Off" else guide.label,
            size = 42.dp,
        ) { selectGuide = true }
    }

    if (selectGuide) PickerDialog("Framing & aspect guides", { selectGuide = false }) {
        for (item in FrameGuide.entries) {
            val label = when (item) {
                FrameGuide.NONE -> "Off"
                FrameGuide.GRID_3X3 -> "Rule of thirds (3×3)"
                FrameGuide.GRID_GOLDEN -> "Golden ratio (φ)"
                FrameGuide.CROSSHAIR -> "Center crosshair"
                FrameGuide.RATIO_2_39 -> "Cinema 2.39∶1"
                FrameGuide.RATIO_16_9 -> "Widescreen 16∶9"
                FrameGuide.RATIO_4_3 -> "Sensor 4∶3"
                FrameGuide.RATIO_1_1 -> "Square 1∶1"
            }
            Choice(label, item == settings.frameGuide) {
                send(CameraIntent.SetFrameGuide(item))
                selectGuide = false
            }
        }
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
            IrisActionButton("$ire IRE", primary = true, accent = IrisPalette.Amber, description = "Apply threshold") {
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
    val ink = IrisPalette.Ink.copy(alpha = 0.55f)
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
            drawLine(IrisPalette.Violet.copy(alpha = 0.58f), Offset(x, 0f), Offset(x, size.height), stroke)
            drawLine(IrisPalette.Violet.copy(alpha = 0.58f), Offset(0f, y), Offset(size.width, y), stroke)
        }
    } else if (guide == FrameGuide.CROSSHAIR) {
        val arm = size.minDimension * 0.048f
        val gap = 7.dp.toPx()
        val mark = IrisPalette.Cyan.copy(alpha = 0.88f)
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
        drawRect(IrisPalette.Violet.copy(alpha = 0.72f), box.topLeft, box.size, style = Stroke(stroke * 1.2f))
    }
}

private fun DrawScope.leveler(level: DeviceLevelState) {
    val arm = size.minDimension * 0.16f
    val color = if (level.isLevel) IrisPalette.Cyan else IrisPalette.Ink.copy(alpha = 0.85f)
    val horizon = center + Offset(0f, arm * (level.pitchDegrees / 30f).coerceIn(-1f, 1f))
    fun glowLine(a: Offset, b: Offset) {
        if (level.isLevel) {
            drawIntoCanvas { canvas ->
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = IrisPalette.Cyan.copy(alpha = 0.65f).toArgb()
                    strokeWidth = 3.5.dp.toPx()
                    strokeCap = Paint.Cap.ROUND
                    maskFilter = BlurMaskFilter(6.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
                }
                canvas.nativeCanvas.drawLine(a.x, a.y, b.x, b.y, p)
            }
        }
        drawLine(Color.Black.copy(alpha = 0.55f), a, b, 3.dp.toPx(), StrokeCap.Round)
        drawLine(color, a, b, 1.6.dp.toPx(), StrokeCap.Round)
    }
    for (side in listOf(-1, 1)) {
        glowLine(center + Offset(side * arm * 1.08f, 0f), center + Offset(side * arm * 1.32f, 0f))
    }
    // Illuminated floating bubble
    if (level.isLevel) {
        drawIntoCanvas { canvas ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = IrisPalette.Cyan.copy(alpha = 0.75f).toArgb()
                maskFilter = BlurMaskFilter(6.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
            }
            canvas.nativeCanvas.drawCircle(center.x, center.y, 4.dp.toPx(), p)
        }
        drawCircle(IrisPalette.Cyan, 3.8.dp.toPx(), center)
    } else {
        drawCircle(color, 4.dp.toPx(), center, style = Stroke(1.3.dp.toPx()))
    }
    rotate(-level.rollDegrees, pivot = horizon) {
        glowLine(horizon - Offset(arm, 0f), horizon + Offset(arm, 0f))
        glowLine(horizon, horizon - Offset(0f, 6.dp.toPx()))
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
            .embossedSurface(
                fill = IrisPalette.GlassFill,
                borderColor = IrisPalette.BorderStrong,
                cornerRadius = 16.dp,
                borderWidth = 0.9.dp,
            )
            .clip(RoundedCornerShape(16.dp))
            .semantics { contentDescription = "RGB and luma histogram" }
            .padding(8.dp),
    ) {
        Canvas(Modifier.matchParentSize()) {
            for (i in 1..3) {
                val x = i * size.width / 4
                drawLine(IrisPalette.BorderStrong.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, size.height), 0.7.dp.toPx())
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
            trace(data.luma, IrisPalette.Ink, fill = true)
            trace(data.red, IrisPalette.Coral)
            trace(data.green, IrisPalette.Cyan)
            trace(data.blue, IrisPalette.Violet)
        }
    }
}
