package dev.iris.viewfinder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private fun pointOnArc(center: Offset, radius: Float, angleDeg: Float): Offset {
    val rad = angleDeg * (PI / 180.0)
    return Offset(center.x + radius * cos(rad).toFloat(), center.y + radius * sin(rad).toFloat())
}

private fun DrawScope.drawProgressArc(
    color: Color,
    topLeft: Offset,
    arcSize: Size,
    startAngle: Float,
    sweepAngle: Float,
    strokeWidth: Float,

) {
    drawArc(
        color = color,
        startAngle = startAngle,
        sweepAngle = sweepAngle,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
    )
}

private fun angleFraction(
    touch: Offset,
    center: Offset,
    startDeg: Float,
    sweepDeg: Float,
): Float {
    val raw = Math.toDegrees(atan2((touch.y - center.y).toDouble(), (touch.x - center.x).toDouble())).toFloat()
    val mid = startDeg + sweepDeg / 2f
    var delta = (raw - mid) % 360f
    if (delta > 180f) delta -= 360f
    if (delta < -180f) delta += 360f
    return ((delta + sweepDeg / 2f) / sweepDeg).coerceIn(0f, 1f)
}

/**
 * Each dial owns one parameter. The buttons step through exact hardware detents.
 */
@Composable
internal fun RotaryArcDial(
    name: String,
    labels: List<String>,
    index: Int,
    description: String,
    accent: Color = AccentPrimary,
    majorCount: Int = 5,
    zeroIndex: Int? = null,
    filledTrack: Boolean = false,
    trackGradient: List<Color>? = null,
    strip: (@Composable () -> Unit)? = null,
    kelvin: Int? = null,
    centerBadge: (@Composable () -> Unit)? = null,
    onDragActive: ((Boolean) -> Unit)? = null,
    onSelect: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val haptics = rememberTactileHaptics()
    val hapticsOn by rememberUpdatedState(DialFeedback.current)
    val measurer = rememberTextMeasurer(cacheSize = 24)
    val currentIdx by rememberUpdatedState(index.coerceIn(0, labels.lastIndex))
    val select by rememberUpdatedState(onSelect)
    val dragCallback by rememberUpdatedState(onDragActive)
    var draggingFraction by remember(name, labels) { mutableStateOf<Float?>(null) }
    val last = labels.lastIndex.coerceAtLeast(1)

    val startDeg = -146f
    val sweepDeg = 112f // symmetric top arch from -146° to -34°

    val displayFraction = draggingFraction ?: (currentIdx.toFloat() / last)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (strip == null) 164.dp else 112.dp)
            .clipToBounds()
            .semantics {
                contentDescription = "$name dial"
                stateDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(
                    currentIdx.toFloat(),
                    0f..labels.lastIndex.toFloat(),
                    (labels.size - 2).coerceAtLeast(0),
                )
                setProgress { value ->
                    select(value.roundToInt().coerceIn(0, labels.lastIndex))
                    true
                }
            }
            .pointerInput(name, labels) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val radius = minOf(size.width * 0.39f, size.height * 1.18f)
                    val arcCenter = Offset(size.width / 2f, radius + 42.dp.toPx())
                    val delta = down.position - arcCenter
                    if (abs(delta.getDistance() - radius) > 32.dp.toPx() || delta.y > -radius * 0.36f) {
                        return@awaitEachGesture
                    }
                    down.consume()
                    // A tap on the measured AUTO position must also take manual control.
                    var lastEmitted = -1
                    var hitBoundary = false

                    fun applyFraction(rawFrac: Float) {
                        val clamped = rawFrac.coerceIn(0f, 1f)
                        val next = (clamped * last).roundToInt().coerceIn(0, labels.lastIndex)
                        draggingFraction = next.toFloat() / last
                        if (rawFrac <= 0f || rawFrac >= 1f) {
                            if (!hitBoundary) {
                                haptics.bump(hapticsOn)
                                hitBoundary = true
                            }
                        } else {
                            hitBoundary = false
                        }
                        if (next != lastEmitted) {
                            if (zeroIndex != null && next == zeroIndex) {
                                haptics.bump(hapticsOn)
                            } else {
                                haptics.tick(hapticsOn)
                            }
                            lastEmitted = next
                            select(next)
                        }
                    }

                    // End the same gesture even if the user switches tabs during a focus drag.
                    val gesture = dragCallback
                    try {
                        gesture?.invoke(true)
                        applyFraction(angleFraction(down.position, arcCenter, startDeg, sweepDeg))
                        drag(down.id) { change ->
                            change.consume()
                            applyFraction(angleFraction(change.position, arcCenter, startDeg, sweepDeg))
                        }
                    } finally {
                        draggingFraction = null
                        gesture?.invoke(false)
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = minOf(size.width * 0.39f, size.height * 1.18f)
            val arcCenter = Offset(size.width / 2f, radius + 42.dp.toPx())
            val arcSize = Size(radius * 2f, radius * 2f)
            val topLeft = Offset(arcCenter.x - radius, arcCenter.y - radius)
            val trackW = 10.dp.toPx()

            // Outer recessed dark glass groove
            drawArc(
                color = Surface3,
                startAngle = startDeg,
                sweepAngle = sweepDeg,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = trackW + 3.dp.toPx(), cap = StrokeCap.Round),
            )
            // Embossed rim stroke
            drawArc(
                color = BorderStrong.copy(alpha = 0.72f),
                startAngle = startDeg,
                sweepAngle = sweepDeg,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = trackW + 2.dp.toPx(), cap = StrokeCap.Round),
            )
            // Inner slate track or gradient (e.g. WB Kelvin)
            if (trackGradient != null) {
                drawArc(
                    brush = Brush.horizontalGradient(
                        colors = trackGradient,
                        startX = arcCenter.x - radius,
                        endX = arcCenter.x + radius,
                    ),
                    startAngle = startDeg,
                    sweepAngle = sweepDeg,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = trackW - 2.dp.toPx(), cap = StrokeCap.Round),
                )
            } else {
                drawArc(
                    color = Surface2,
                    startAngle = startDeg,
                    sweepAngle = sweepDeg,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = trackW - 1.5.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            // Knurled micro-tick marks along outer arc rim
            // Keep ticks distinct on dense scales while preserving every selectable detent.
            val tickCount = last.coerceAtMost(64)
            val activeDeg = startDeg + sweepDeg * displayFraction
            for (i in 0..tickCount) {
                val frac = i.toFloat() / tickCount
                val deg = startDeg + sweepDeg * frac
                val isMajor = i % (tickCount / (majorCount - 1).coerceAtLeast(1)).coerceAtLeast(1) == 0
                val inner = pointOnArc(arcCenter, radius + trackW / 2f + 2.dp.toPx(), deg)
                val outer = pointOnArc(arcCenter, radius + trackW / 2f + (if (isMajor) 9.dp else 5.5.dp).toPx(), deg)
                val atIndex = i * last == currentIdx * tickCount
                drawLine(
                    color = when {
                        atIndex -> accent
                        isMajor -> TextSecondary.copy(alpha = 0.8f)
                        else -> TextDisabled.copy(alpha = 0.55f)
                    },
                    start = inner,
                    end = outer,
                    strokeWidth = (if (isMajor) 1.5.dp else 1.dp).toPx(),
                    cap = StrokeCap.Round,
                )
            }


            if (zeroIndex != null) {
                val zeroFrac = zeroIndex.toFloat() / last
                val zeroDeg = startDeg + sweepDeg * zeroFrac
                val span = activeDeg - zeroDeg
                if (abs(span) > 0.5f) {
                    drawProgressArc(
                        color = accent,
                        topLeft = topLeft,
                        arcSize = arcSize,
                        startAngle = if (span >= 0f) zeroDeg else activeDeg,
                        sweepAngle = abs(span),
                        strokeWidth = 3.5.dp.toPx(),

                    )
                }
            } else if (filledTrack && displayFraction > 0.01f) {
                drawProgressArc(
                    color = accent,
                    topLeft = topLeft,
                    arcSize = arcSize,
                    startAngle = startDeg,
                    sweepAngle = sweepDeg * displayFraction,
                    strokeWidth = 4.dp.toPx(),

                )
            }

            // Major arc labels outside the ticks
            val labelStyle = TextStyle(
                color = TextSecondary,
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.Medium,
            )
            val labelIndices = buildList {
                if (labels.size <= majorCount) {
                    addAll(labels.indices)
                } else {
                    for (m in 0 until majorCount) {
                        add(((labels.lastIndex * m).toFloat() / (majorCount - 1)).roundToInt())
                    }
                }
            }.distinct()
            var rightEdge = 0f
            for (li in labelIndices) {
                val frac = li.toFloat() / last
                val deg = startDeg + sweepDeg * frac
                val terminal = li == 0 || li == last
                val pos = pointOnArc(arcCenter, radius + trackW / 2f + (if (terminal) 27.dp else 19.dp).toPx(), deg)
                val tick = labels[li].takeIf { it.endsWith("K") }?.dropLast(1)?.toIntOrNull()
                val exact = if (tick == null) li == currentIdx else kelvin != null && kelvinTickActive(kelvin, tick)
                val layout = measurer.measure(
                    labels[li],
                    labelStyle.copy(
                        color = if (exact) accent else TextSecondary,
                        fontWeight = if (exact) FontWeight.Bold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                val anchor = when (li) { 0 -> 1f; last -> 0f; else -> 0.5f }
                val edge = 8.dp.toPx()
                if (layout.size.width > size.width - 2 * edge) continue
                val x = (pos.x - layout.size.width * anchor).coerceIn(edge, size.width - edge - layout.size.width)
                if (!terminal && x < rightEdge) continue
                // Keep the nearest bottom corner outside the circle of tick tips,
                // including wide focus labels clamped against the ends of the dial.
                val dx = (arcCenter.x.coerceIn(x, x + layout.size.width) - arcCenter.x)
                val outerRadius = radius + trackW / 2f + 12.dp.toPx()
                val bottom = arcCenter.y - kotlin.math.sqrt((outerRadius * outerRadius - dx * dx).coerceAtLeast(0f))
                val top = minOf(pos.y - layout.size.height / 2f, bottom - layout.size.height)
                drawText(layout, topLeft = Offset(x, top.coerceAtLeast(0f)))
                rightEdge = x + layout.size.width + 4.dp.toPx()
            }


            val innerPin = pointOnArc(arcCenter, radius - 6.dp.toPx(), activeDeg)
            val outerPin = pointOnArc(arcCenter, radius + 7.dp.toPx(), activeDeg)
            if (filledTrack) {
                val thumbPos = pointOnArc(arcCenter, radius, activeDeg)
                drawCircle(accent, 7.dp.toPx(), thumbPos)
                drawCircle(Color.White, radius = 3.2.dp.toPx(), center = thumbPos)
            } else {
                drawLine(accent, innerPin, outerPin, 4.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.9f), innerPin, outerPin, 1.5.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
    if (strip != null) strip()
    Box(Modifier.fillMaxWidth().height(if (strip == null) 56.dp else 62.dp).background(Surface1)) {
        for (step in listOf(-1, 1)) {
            val enabled = currentIdx + step in labels.indices
            val action = if (step < 0) "Decrease" else "Increase"
            Box(
                Modifier.align(Alignment.Center).offset(x = (step * 76).dp)
                    .size(48.dp).clip(CircleShape).background(Surface2)
                    .semantics(mergeDescendants = true) { contentDescription = "$action $name" }
                    .clickable(enabled = enabled, role = Role.Button) {
                        val next = currentIdx + step
                        if (next in labels.indices) {
                            haptics.tick(hapticsOn)
                            select(next)
                        }
                    }.clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (step < 0) "−" else "+", color = if (enabled) accent else TextDisabled, fontSize = 20.sp)
            }
        }
        if (centerBadge != null) {
            Box(
                modifier = Modifier.align(Alignment.Center),
                contentAlignment = Alignment.Center,
            ) {
                centerBadge()
            }
        }
    }
}

/**
 * White Balance preset node placed along a graceful arch.
 */
internal data class WbPresetNode(
    val label: String,
    val icon: ImageVector?,
    val kelvin: Int?, // null = AWB
    val enabled: Boolean,
    val selected: Boolean,
)

@Composable
internal fun WhiteBalancePresetArc(nodes: List<WbPresetNode>, onSelect: (Int?) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        nodes.filter { it.enabled }.forEach { node ->
            val fg = if (node.selected) AccentPrimary else TextPrimary
            Column(Modifier.irisChoice(node.selected).semantics(mergeDescendants = true) { contentDescription = node.label }
                .selectable(node.selected, role = Role.RadioButton) { onSelect(node.kelvin) }
                .sizeIn(minWidth = 56.dp, minHeight = 48.dp).padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(node.icon ?: IrisIcons.Aperture, null, Modifier.size(18.dp), tint = fg)
                Text(node.kelvin?.let { "${it}K" } ?: "AWB", color = fg, style = MicroBadge, maxLines = 1)
            }
        }
    }
}

internal fun kelvinTickActive(current: Int, tick: Int) = abs(current - tick) <= 150
