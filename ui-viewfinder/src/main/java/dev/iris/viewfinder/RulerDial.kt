package dev.iris.viewfinder

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

internal val DialFeedback = androidx.compose.runtime.compositionLocalOf { true }

/**
 * Tactile linear vernier ruler dial with rounded embossed track, luminous glowing needle,
 * and VibrationEffect tick/boundary haptics.
 */
@Composable
internal fun RulerDial(
    name: String,
    labels: List<String>,
    index: Int,
    description: String,
    majorEvery: Int,
    accent: Color = IrisPalette.Cyan,
    onSelect: (Int) -> Unit,
) {
    val haptics = rememberTactileHaptics()
    val hapticsOn by rememberUpdatedState(DialFeedback.current)
    val measure = rememberTextMeasurer(cacheSize = 20)
    val selected by rememberUpdatedState(index)
    val select by rememberUpdatedState(onSelect)
    var cursor by remember(name, labels) { mutableStateOf<Float?>(null) }
    val pitch = (72f / majorEvery).dp
    val last = labels.lastIndex

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .embossedSurface(
                fill = IrisPalette.Recessed,
                borderColor = IrisPalette.Border,
                cornerRadius = 18.dp,
            )
            .clip(RoundedCornerShape(18.dp)),
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clipToBounds()
                .semantics {
                    contentDescription = name
                    stateDescription = description
                    progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..last.toFloat(), (last - 1).coerceAtLeast(0))
                    setProgress { value ->
                        select(value.roundToInt().coerceIn(0, last))
                        true
                    }
                }
                .pointerInput(name, labels, pitch) {
                    val spacing = pitch.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var current = selected
                        var position = current.toFloat()
                        var previous = down.position.x
                        var moved = false
                        var hitBoundary = false
                        fun moveTo(tick: Float, tap: Boolean = false) {
                            position = tick.coerceIn(0f, last.toFloat())
                            cursor = position
                            val next = position.roundToInt()
                            if (tick <= 0f || tick >= last.toFloat()) {
                                if (!hitBoundary) {
                                    haptics.bump(hapticsOn)
                                    hitBoundary = true
                                }
                            } else hitBoundary = false
                            if (next != current) {
                                haptics.tick(hapticsOn)
                                current = next
                            } else if (!tap) return
                            select(next)
                        }
                        cursor = position
                        try {
                            val released = drag(down.id) { event ->
                                event.consume()
                                val x = event.position.x
                                if (moved || abs(x - down.position.x) >= viewConfiguration.touchSlop) {
                                    moved = true
                                    moveTo(position + (previous - x) / spacing)
                                    previous = x
                                }
                            }
                            if (released && !moved) {
                                moveTo(position + (down.position.x - size.width / 2f) / spacing, tap = true)
                            }
                        } finally {
                            cursor = null
                        }
                    }
                },
        ) {
            val position = cursor ?: index.toFloat()
            val spacing = pitch.toPx()
            val span = (center.x / spacing).toInt() + 1
            val visible = position.roundToInt()
            val baseline = 25.dp.toPx()
            val style = Mono.copy(color = IrisPalette.InkSecondary.copy(alpha = 0.7f), fontSize = 9.5.sp, lineHeight = 12.sp)
            var rightEdge = Float.NEGATIVE_INFINITY
            for (tick in maxOf(0, visible - span)..minOf(last, visible + span)) {
                val x = center.x + (tick - position) * spacing
                val endpoint = tick == 0 || tick == last
                val major = endpoint || tick % majorEvery == 0
                val top = if (major) 9.dp else 16.dp
                drawLine(
                    color = if (major) IrisPalette.Ink else IrisPalette.Muted.copy(alpha = 0.6f),
                    start = Offset(x, top.toPx()),
                    end = Offset(x, baseline),
                    strokeWidth = (if (major) 1.6.dp else 1.dp).toPx(),
                    cap = StrokeCap.Round,
                )
                if (!major || (!endpoint && last - tick < majorEvery)) continue
                val text = measure.measure(labels[tick], style, maxLines = 1)
                val left = x - text.size.width / 2f
                if (left >= rightEdge) {
                    drawText(text, topLeft = Offset(left, baseline + 5.dp.toPx()))
                    rightEdge = left + text.size.width + 8.dp.toPx()
                }
            }
            // Side edge vignette fade
            val fade = 34.dp.toPx()
            drawRect(Brush.horizontalGradient(listOf(IrisPalette.Recessed, Color.Transparent), 0f, fade))
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, IrisPalette.Recessed), size.width - fade, size.width))
            // Luminous glowing center index needle
            drawIntoCanvas { canvas ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accent.copy(alpha = 0.7f).toArgb()
                    strokeWidth = 4.dp.toPx()
                    strokeCap = Paint.Cap.ROUND
                    maskFilter = BlurMaskFilter(7.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
                }
                canvas.nativeCanvas.drawLine(center.x, 5.dp.toPx(), center.x, baseline + 3.dp.toPx(), paint)
            }
            drawLine(
                color = accent,
                start = Offset(center.x, 5.dp.toPx()),
                end = Offset(center.x, baseline + 3.dp.toPx()),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(Color.White, 2.dp.toPx(), Offset(center.x, 5.dp.toPx()))
        }
    }
}
