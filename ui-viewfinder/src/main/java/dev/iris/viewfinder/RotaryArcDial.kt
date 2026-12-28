package dev.iris.viewfinder

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private fun pointOnArc(center: Offset, radius: Float, angleDeg: Float): Offset {
    val rad = angleDeg * (PI / 180.0)
    return Offset(center.x + radius * cos(rad).toFloat(), center.y + radius * sin(rad).toFloat())
}

private fun DrawScope.drawGlowLine(
    color: Color,
    start: Offset,
    end: Offset,
    strokeWidth: Float,
    glowRadius: Float,
    alpha: Float = 0.65f,
) {
    drawIntoCanvas { canvas ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.copy(alpha = alpha).toArgb()
            this.strokeWidth = strokeWidth
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            maskFilter = BlurMaskFilter(glowRadius, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.nativeCanvas.drawLine(start.x, start.y, end.x, end.y, paint)
    }
    drawLine(color = color, start = start, end = end, strokeWidth = strokeWidth, cap = StrokeCap.Round)
}

private fun DrawScope.drawGlowArc(
    color: Color,
    topLeft: Offset,
    arcSize: Size,
    startAngle: Float,
    sweepAngle: Float,
    strokeWidth: Float,
    glowRadius: Float,
    alpha: Float = 0.55f,
) {
    drawIntoCanvas { canvas ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.copy(alpha = alpha).toArgb()
            this.strokeWidth = strokeWidth
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            maskFilter = BlurMaskFilter(glowRadius, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.nativeCanvas.drawArc(
            topLeft.x,
            topLeft.y,
            topLeft.x + arcSize.width,
            topLeft.y + arcSize.height,
            startAngle,
            sweepAngle,
            false,
            paint,
        )
    }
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

private fun DrawScope.drawGlowCircle(
    color: Color,
    center: Offset,
    radius: Float,
    glowRadius: Float,
    alpha: Float = 0.65f,
) {
    drawIntoCanvas { canvas ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.copy(alpha = alpha).toArgb()
            maskFilter = BlurMaskFilter(glowRadius, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.nativeCanvas.drawCircle(center.x, center.y, radius, paint)
    }
    drawCircle(color = color, radius = radius, center = center)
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
 * Curved knurled rotary arc dial with luminous glowing indicator/track and tactile haptics.
 * Used for EV compensation, Manual Focus (MF), and White Balance Kelvin/Tint fine tuning.
 */
@Composable
internal fun RotaryArcDial(
    name: String,
    labels: List<String>,
    index: Int,
    description: String,
    accent: Color = IrisPalette.Cyan,
    majorCount: Int = 5,
    zeroIndex: Int? = null,
    filledTrack: Boolean = false,
    trackGradient: List<Color>? = null,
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
            .height(114.dp)
            .clipToBounds()
            .semantics {
                contentDescription = name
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
                    down.consume()
                    val radius = minOf(size.width * 0.44f, size.height * 1.10f)
                    val arcCenter = Offset(size.width / 2f, radius + 38.dp.toPx())
                    var lastEmitted = currentIdx
                    var hitBoundary = false

                    fun applyFraction(rawFrac: Float) {
                        val clamped = rawFrac.coerceIn(0f, 1f)
                        draggingFraction = clamped
                        val next = (clamped * last).roundToInt().coerceIn(0, labels.lastIndex)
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
            val radius = minOf(size.width * 0.44f, size.height * 1.10f)
            val arcCenter = Offset(size.width / 2f, radius + 38.dp.toPx())
            val arcSize = Size(radius * 2f, radius * 2f)
            val topLeft = Offset(arcCenter.x - radius, arcCenter.y - radius)
            val trackW = 10.dp.toPx()

            // Outer recessed dark glass groove
            drawArc(
                color = IrisPalette.Recessed,
                startAngle = startDeg,
                sweepAngle = sweepDeg,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = trackW + 3.dp.toPx(), cap = StrokeCap.Round),
            )
            // Embossed rim stroke
            drawArc(
                color = IrisPalette.BorderStrong.copy(alpha = 0.72f),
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
                    color = IrisPalette.Raised,
                    startAngle = startDeg,
                    sweepAngle = sweepDeg,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = trackW - 1.5.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            // Knurled micro-tick marks along outer arc rim
            val tickCount = 32
            val activeDeg = startDeg + sweepDeg * displayFraction
            for (i in 0..tickCount) {
                val frac = i.toFloat() / tickCount
                val deg = startDeg + sweepDeg * frac
                val isMajor = i % (tickCount / (majorCount - 1).coerceAtLeast(1)).coerceAtLeast(1) == 0
                val inner = pointOnArc(arcCenter, radius + trackW / 2f + 2.dp.toPx(), deg)
                val outer = pointOnArc(arcCenter, radius + trackW / 2f + (if (isMajor) 9.dp else 5.5.dp).toPx(), deg)
                val nearActive = abs(deg - activeDeg) < 6f
                drawLine(
                    color = when {
                        nearActive -> accent
                        isMajor -> IrisPalette.InkSecondary.copy(alpha = 0.8f)
                        else -> IrisPalette.Muted.copy(alpha = 0.55f)
                    },
                    start = inner,
                    end = outer,
                    strokeWidth = (if (isMajor) 1.5.dp else 1.dp).toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // Luminous active arc fill (from zero for EV, or from left for MF/filled dials)
            if (zeroIndex != null) {
                val zeroFrac = zeroIndex.toFloat() / last
                val zeroDeg = startDeg + sweepDeg * zeroFrac
                val span = activeDeg - zeroDeg
                if (abs(span) > 0.5f) {
                    drawGlowArc(
                        color = accent,
                        topLeft = topLeft,
                        arcSize = arcSize,
                        startAngle = if (span >= 0f) zeroDeg else activeDeg,
                        sweepAngle = abs(span),
                        strokeWidth = 3.5.dp.toPx(),
                        glowRadius = 8.dp.toPx(),
                        alpha = 0.55f,
                    )
                }
            } else if (filledTrack && displayFraction > 0.01f) {
                drawGlowArc(
                    color = accent,
                    topLeft = topLeft,
                    arcSize = arcSize,
                    startAngle = startDeg,
                    sweepAngle = sweepDeg * displayFraction,
                    strokeWidth = 4.dp.toPx(),
                    glowRadius = 9.dp.toPx(),
                    alpha = 0.55f,
                )
            }

            // Major arc labels outside the ticks
            val labelStyle = TextStyle(
                color = IrisPalette.InkMuted,
                fontSize = 9.5.sp,
                fontFamily = FontFamily.SansSerif,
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
            for (li in labelIndices) {
                val frac = li.toFloat() / last
                val deg = startDeg + sweepDeg * frac
                val pos = pointOnArc(arcCenter, radius + trackW / 2f + 19.dp.toPx(), deg)
                val isClosest = abs(li - currentIdx) <= (labels.size / (majorCount * 2).coerceAtLeast(1))
                val layout = measurer.measure(
                    labels[li],
                    labelStyle.copy(
                        color = if (isClosest) accent else IrisPalette.InkMuted,
                        fontWeight = if (isClosest) FontWeight.Bold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                drawText(
                    layout,
                    topLeft = Offset(pos.x - layout.size.width / 2f, pos.y - layout.size.height / 2f),
                )
            }

            // Glowing active indicator needle / thumb
            val innerPin = pointOnArc(arcCenter, radius - 6.dp.toPx(), activeDeg)
            val outerPin = pointOnArc(arcCenter, radius + 7.dp.toPx(), activeDeg)
            if (filledTrack) {
                val thumbPos = pointOnArc(arcCenter, radius, activeDeg)
                drawGlowCircle(accent, thumbPos, 7.dp.toPx(), 11.dp.toPx(), 0.7f)
                drawCircle(Color.White, radius = 3.2.dp.toPx(), center = thumbPos)
            } else {
                drawGlowLine(accent, innerPin, outerPin, 4.dp.toPx(), 10.dp.toPx(), 0.75f)
                drawLine(Color.White.copy(alpha = 0.9f), innerPin, outerPin, 1.5.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        if (centerBadge != null) {
            Box(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                centerBadge()
            }
        }
    }
}

/**
 * Dual concentric rotary wheel for ISO (outer Amber arc) and Shutter Speed (inner Cyan arc).
 * Mirrors the "ISO / Shutter Speed Wheel" from the Tactile Material You reference image.
 */
@Composable
internal fun DualExposureWheel(
    isoStops: List<Int>,
    isoIndex: Int,
    shutterStops: List<Long>,
    shutterIndex: Int,
    isoLabel: String,
    shutterLabel: String,
    formatIso: (Int) -> String,
    formatShutter: (Long) -> String,
    onIsoSelect: (Int) -> Unit,
    onShutterSelect: (Long) -> Unit,
    onResetClick: () -> Unit,
) {
    val haptics = rememberTactileHaptics()
    val hapticsOn by rememberUpdatedState(DialFeedback.current)
    val measurer = rememberTextMeasurer(cacheSize = 24)
    val curIsoIdx by rememberUpdatedState(isoIndex.coerceIn(0, isoStops.lastIndex.coerceAtLeast(0)))
    val curShutterIdx by rememberUpdatedState(shutterIndex.coerceIn(0, shutterStops.lastIndex.coerceAtLeast(0)))
    val selectIso by rememberUpdatedState(onIsoSelect)
    val selectShutter by rememberUpdatedState(onShutterSelect)

    var dragIso by remember(isoStops) { mutableStateOf<Float?>(null) }
    var dragShutter by remember(shutterStops) { mutableStateOf<Float?>(null) }

    val startDeg = -170f
    val sweepDeg = 160f

    val isoFrac = dragIso ?: if (isoStops.size > 1) curIsoIdx.toFloat() / isoStops.lastIndex else 0.5f
    val shutFrac = dragShutter ?: if (shutterStops.size > 1) curShutterIdx.toFloat() / shutterStops.lastIndex else 0.5f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(152.dp)
            .clipToBounds()
            .semantics {
                contentDescription = "ISO and shutter dual wheel"
                stateDescription = "ISO $isoLabel, Shutter $shutterLabel"
            }
            .pointerInput(isoStops, shutterStops) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val outerR = minOf(size.width * 0.42f, size.height * 0.82f)
                    val innerR = (outerR - 30.dp.toPx()).coerceAtLeast(32.dp.toPx())
                    val midR = (outerR + innerR) / 2f
                    val center = Offset(size.width / 2f, size.height - 6.dp.toPx())
                    val dist = hypot(down.position.x - center.x, down.position.y - center.y)
                    if (dist < innerR - 22.dp.toPx()) return@awaitEachGesture
                    down.consume()
                    val editingIso = if (isoStops.isNotEmpty() && shutterStops.isNotEmpty()) {
                        dist >= midR
                    } else {
                        isoStops.isNotEmpty()
                    }
                    var lastEmitted = if (editingIso) curIsoIdx else curShutterIdx
                    var boundaryHit = false

                    fun apply(raw: Float) {
                        val clamped = raw.coerceIn(0f, 1f)
                        val stopsSize = if (editingIso) isoStops.size else shutterStops.size
                        if (stopsSize == 0) return
                        if (editingIso) dragIso = clamped else dragShutter = clamped
                        val maxIdx = (stopsSize - 1).coerceAtLeast(1)
                        val next = (clamped * maxIdx).roundToInt().coerceIn(0, stopsSize - 1)
                        if (raw <= 0f || raw >= 1f) {
                            if (!boundaryHit) { haptics.bump(hapticsOn); boundaryHit = true }
                        } else boundaryHit = false
                        if (next != lastEmitted) {
                            haptics.tick(hapticsOn)
                            lastEmitted = next
                            if (editingIso) selectIso(isoStops[next]) else selectShutter(shutterStops[next])
                        }
                    }

                    apply(angleFraction(down.position, center, startDeg, sweepDeg))
                    try {
                        drag(down.id) { change ->
                            change.consume()
                            apply(angleFraction(change.position, center, startDeg, sweepDeg))
                        }
                    } finally {
                        dragIso = null
                        dragShutter = null
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val outerR = minOf(size.width * 0.42f, size.height * 0.82f)
            val innerR = (outerR - 30.dp.toPx()).coerceAtLeast(32.dp.toPx())
            val center = Offset(size.width / 2f, size.height - 6.dp.toPx())

            // Recessed semicircular housing
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(IrisPalette.RaisedActive, IrisPalette.Recessed),
                    center = center,
                    radius = outerR + 10.dp.toPx(),
                ),
                radius = outerR + 10.dp.toPx(),
                center = center,
            )
            drawCircle(
                color = IrisPalette.BorderStrong,
                radius = outerR + 10.dp.toPx(),
                center = center,
                style = Stroke(1.dp.toPx()),
            )

            // Outer Amber ISO ring
            if (isoStops.isNotEmpty()) {
                val tl = Offset(center.x - outerR, center.y - outerR)
                val sz = Size(outerR * 2f, outerR * 2f)
                drawArc(IrisPalette.Border, startDeg, sweepDeg, false, tl, sz, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                val isoDeg = startDeg + sweepDeg * isoFrac
                drawGlowArc(IrisPalette.Amber, tl, sz, startDeg, sweepDeg * isoFrac, 3.5.dp.toPx(), 7.dp.toPx(), 0.5f)
                val isoPos = pointOnArc(center, outerR, isoDeg)
                drawGlowCircle(IrisPalette.Amber, isoPos, 5.5.dp.toPx(), 9.dp.toPx(), 0.7f)
                drawCircle(Color.White, 2.5.dp.toPx(), isoPos)

                val steps = minOf(6, isoStops.size)
                val style = TextStyle(color = IrisPalette.Amber.copy(alpha = 0.85f), fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
                for (i in 0 until steps) {
                    val idx = if (steps == 1) 0 else (isoStops.lastIndex * i / (steps - 1f)).roundToInt()
                    val t = if (steps == 1) 0.5f else i / (steps - 1f)
                    val deg = (startDeg + 4f) + (sweepDeg - 8f) * t
                    val p = pointOnArc(center, outerR - 14.dp.toPx(), deg)
                    val m = measurer.measure(formatIso(isoStops[idx]), style, maxLines = 1)
                    drawText(m, topLeft = Offset(p.x - m.size.width / 2f, p.y - m.size.height / 2f))
                }
            }

            // Inner Cyan Shutter ring
            if (shutterStops.isNotEmpty()) {
                val tl = Offset(center.x - innerR, center.y - innerR)
                val sz = Size(innerR * 2f, innerR * 2f)
                drawArc(IrisPalette.Border, startDeg, sweepDeg, false, tl, sz, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                val shutDeg = startDeg + sweepDeg * shutFrac
                drawGlowArc(IrisPalette.Cyan, tl, sz, startDeg, sweepDeg * shutFrac, 3.5.dp.toPx(), 7.dp.toPx(), 0.5f)
                val shutPos = pointOnArc(center, innerR, shutDeg)
                drawGlowCircle(IrisPalette.Cyan, shutPos, 5.5.dp.toPx(), 9.dp.toPx(), 0.7f)
                drawCircle(Color.White, 2.5.dp.toPx(), shutPos)

                val steps = minOf(5, shutterStops.size)
                val style = TextStyle(color = IrisPalette.Cyan.copy(alpha = 0.88f), fontSize = 8.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
                for (i in 0 until steps) {
                    val idx = if (steps == 1) 0 else (shutterStops.lastIndex * i / (steps - 1f)).roundToInt()
                    val t = if (steps == 1) 0.5f else i / (steps - 1f)
                    val deg = (startDeg + 6f) + (sweepDeg - 12f) * t
                    val p = pointOnArc(center, innerR - 15.dp.toPx(), deg)
                    val m = measurer.measure(formatShutter(shutterStops[idx]), style, maxLines = 1)
                    val x = when {
                        steps > 1 && i == 0 -> p.x - m.size.width * 0.15f
                        steps > 1 && i == steps - 1 -> p.x - m.size.width * 0.85f
                        else -> p.x - m.size.width / 2f
                    }
                    drawText(m, topLeft = Offset(x, p.y - m.size.height / 2f))
                }
            }
        }
        // Center glowing stopwatch/auto reset badge
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
                .size(44.dp)
                .luminousGlow(IrisPalette.Cyan, enabled = true, radius = 8.dp, alpha = 0.35f, isCircle = true)
                .background(IrisPalette.RaisedActive, CircleShape)
                .border(1.dp, IrisPalette.Cyan.copy(alpha = 0.7f), CircleShape)
                .clip(CircleShape)
                .semantics { contentDescription = "Reset ISO and shutter to Auto" }
                .clickable(role = Role.Button) {
                    haptics.click(hapticsOn)
                    onResetClick()
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = IrisIcons.ShutterDial,
                contentDescription = null,
                tint = IrisPalette.Cyan,
                modifier = Modifier.size(20.dp),
            )
        }
        // Floating corner readouts
        Text(
            text = "ISO $isoLabel",
            modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 6.dp),
            style = MaterialTheme.typography.labelSmall.copy(color = IrisPalette.Amber, fontWeight = FontWeight.Bold),
        )
        Text(
            text = shutterLabel,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 6.dp),
            style = MaterialTheme.typography.labelSmall.copy(color = IrisPalette.Cyan, fontWeight = FontWeight.Bold),
        )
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
internal fun WhiteBalancePresetArc(
    nodes: List<WbPresetNode>,
    onSelect: (Int?) -> Unit,
) {
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        nodes.forEachIndexed { idx, node ->
            val mid = (nodes.size - 1) / 2f
            val archDrop = abs(idx - mid) * abs(idx - mid) * 2.5f
            val accent = if (node.kelvin == null) IrisPalette.Cyan else IrisPalette.Amber
            Box(
                modifier = Modifier
                    .offset { IntOffset(0, archDrop.dp.roundToPx()) }
                    .size(40.dp)
                    .luminousGlow(
                        color = accent,
                        enabled = node.selected && node.enabled,
                        radius = 8.dp,
                        alpha = 0.5f,
                        isCircle = true,
                    )
                    .background(
                        color = if (node.selected) IrisPalette.RaisedActive else IrisPalette.GlassFill,
                        shape = CircleShape,
                    )
                    .border(
                        width = if (node.selected) 1.25.dp else 0.85.dp,
                        color = when {
                            !node.enabled -> IrisPalette.Border.copy(alpha = 0.4f)
                            node.selected -> accent
                            else -> IrisPalette.BorderStrong
                        },
                        shape = CircleShape,
                    )
                    .clip(CircleShape)
                    .semantics { contentDescription = node.label }
                    .clickable(enabled = node.enabled, role = Role.RadioButton) {
                        haptics.click(hapticsOn)
                        onSelect(node.kelvin)
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (node.icon != null) {
                    Icon(
                        imageVector = node.icon,
                        contentDescription = null,
                        tint = when {
                            !node.enabled -> IrisPalette.InkDim
                            node.selected -> accent
                            else -> IrisPalette.InkSecondary
                        },
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Text(
                        text = node.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = when {
                                !node.enabled -> IrisPalette.InkDim
                                node.selected -> accent
                                else -> IrisPalette.InkSecondary
                            },
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
            }
        }
    }
}

/**
 * Tactile Radial Lens / Optical Wheel driven strictly by runtime discovered LensPills.
 * Never hardcodes lens IDs or zoom stops.
 */
@Composable
internal fun RadialLensArc(
    labels: List<String>,
    selectedIndex: Int,
    enabledFlags: List<Boolean>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    if (labels.isEmpty()) return
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(IrisPalette.Surface.copy(alpha = 0.94f), RoundedCornerShape(22.dp))
            .border(1.dp, IrisPalette.BorderStrong, RoundedCornerShape(22.dp))
            .padding(vertical = 8.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(72.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val radius = minOf(size.width * 0.44f, size.height * 1.45f)
                val center = Offset(size.width / 2f, radius + 16.dp.toPx())
                val startDeg = -142f
                val sweepDeg = 104f
                val tl = Offset(center.x - radius, center.y - radius)
                val sz = Size(radius * 2f, radius * 2f)

                drawArc(IrisPalette.BorderStrong, startDeg, sweepDeg, false, tl, sz, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                for (i in 0..24) {
                    val deg = startDeg + sweepDeg * (i / 24f)
                    val inner = pointOnArc(center, radius - 4.dp.toPx(), deg)
                    val outer = pointOnArc(center, radius + 4.dp.toPx(), deg)
                    drawLine(IrisPalette.Muted.copy(alpha = 0.65f), inner, outer, 1.dp.toPx(), StrokeCap.Round)
                }
                if (labels.size > 1 && selectedIndex in labels.indices) {
                    val frac = selectedIndex.toFloat() / labels.lastIndex
                    val deg = startDeg + sweepDeg * frac
                    val activePos = pointOnArc(center, radius, deg)
                    drawGlowCircle(IrisPalette.Cyan, activePos, 6.dp.toPx(), 10.dp.toPx(), 0.7f)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                labels.forEachIndexed { idx, label ->
                    val active = idx == selectedIndex
                    val enabled = enabledFlags.getOrElse(idx) { true }
                    val mid = (labels.size - 1) / 2f
                    val lift = (1f - (idx - mid) * (idx - mid) / (mid * mid).coerceAtLeast(1f)) * 12f
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(0, (-lift).dp.roundToPx()) }
                            .luminousGlow(IrisPalette.Cyan, enabled = active, radius = 9.dp, cornerRadius = 14.dp, alpha = 0.55f)
                            .embossedSurface(
                                fill = if (active) IrisPalette.RaisedActive else IrisPalette.Raised,
                                borderColor = if (active) IrisPalette.Cyan else IrisPalette.BorderStrong,
                                glowAccent = if (active) IrisPalette.Cyan else null,
                                cornerRadius = 14.dp,
                            )
                            .clip(RoundedCornerShape(14.dp))
                            .sizeIn(minWidth = 44.dp, minHeight = 36.dp)
                            .clickable(enabled = enabled, role = Role.RadioButton) {
                                haptics.click(hapticsOn)
                                onSelect(idx)
                            }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = when {
                                    !enabled -> IrisPalette.InkDim
                                    active -> IrisPalette.Cyan
                                    else -> IrisPalette.Ink
                                },
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            ),
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .clickable(role = Role.Button, onClick = onDismiss)
                .sizeIn(minWidth = 48.dp, minHeight = 36.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(IrisIcons.Close, contentDescription = "Close lens wheel", tint = IrisPalette.InkMuted, modifier = Modifier.size(16.dp))
        }
    }
}
