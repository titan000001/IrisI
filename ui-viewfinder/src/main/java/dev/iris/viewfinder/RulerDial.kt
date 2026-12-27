package dev.iris.viewfinder

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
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
 * Machined vernier scale dial carved flush into the deck.
 * Full-bleed between top and bottom hairlines — zero floating rounded pill boxes.
 */
@Composable
internal fun RulerDial(
    name: String,
    labels: List<String>,
    index: Int,
    description: String,
    majorEvery: Int,
    onSelect: (Int) -> Unit,
) {
    val host = LocalView.current
    val haptics by rememberUpdatedState(DialFeedback.current)
    val measure = rememberTextMeasurer(cacheSize = 20)
    val selected by rememberUpdatedState(index)
    val select by rememberUpdatedState(onSelect)
    var cursor by remember(name, labels) { mutableStateOf<Float?>(null) }
    val pitch = (72f / majorEvery).dp
    val last = labels.lastIndex

    Column(Modifier.fillMaxWidth().background(Bench.Recessed)) {
        Hairline()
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
                        fun moveTo(tick: Float, tap: Boolean = false) {
                            position = tick.coerceIn(0f, last.toFloat())
                            cursor = position
                            val next = position.roundToInt()
                            if (next != current) {
                                if (haptics) host.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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
            val baseline = 24.dp.toPx()
            val style = Mono.copy(color = Bench.Bone.copy(alpha = 0.65f), fontSize = 10.sp, lineHeight = 12.sp)
            var rightEdge = Float.NEGATIVE_INFINITY
            for (tick in maxOf(0, visible - span)..minOf(last, visible + span)) {
                val x = center.x + (tick - position) * spacing
                val endpoint = tick == 0 || tick == last
                val major = endpoint || tick % majorEvery == 0
                val top = if (major) 9.dp else 16.dp
                drawLine(
                    color = if (major) Bench.Bone else Bench.InkDim,
                    start = Offset(x, top.toPx()),
                    end = Offset(x, baseline),
                    strokeWidth = (if (major) 1.2.dp else 0.8.dp).toPx(),
                )
                if (!major || (!endpoint && last - tick < majorEvery)) continue
                val text = measure.measure(labels[tick], style, maxLines = 1)
                val left = x - text.size.width / 2f
                if (left >= rightEdge) {
                    drawText(text, topLeft = Offset(left, baseline + 5.dp.toPx()))
                    rightEdge = left + text.size.width + 8.dp.toPx()
                }
            }
            val fadeW = 40.dp.toPx()
            drawRect(Brush.horizontalGradient(listOf(Bench.Recessed, Color.Transparent), 0f, fadeW), size = size.copy(width = fadeW))
            drawRect(
                Brush.horizontalGradient(listOf(Color.Transparent, Bench.Recessed), size.width - fadeW, size.width),
                topLeft = Offset(size.width - fadeW, 0f),
                size = size.copy(width = fadeW),
            )
            // Engraved brass index mark
            val tri = Path().apply {
                moveTo(center.x - 3.5.dp.toPx(), 0f)
                lineTo(center.x + 3.5.dp.toPx(), 0f)
                lineTo(center.x, 5.dp.toPx())
                close()
            }
            drawPath(tri, Bench.Brass)
            drawLine(Bench.Brass, Offset(center.x, 4.dp.toPx()), Offset(center.x, baseline + 2.dp.toPx()), 1.8.dp.toPx())
        }
        Hairline()
    }
}
