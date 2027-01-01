package dev.iris.viewfinder

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraPhase
import dev.iris.camera.CameraState
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import java.util.Locale

@Composable
internal fun VideoZoomControls(factor: Float, enabled: Boolean, expanded: Boolean, toggle: () -> Unit, reset: () -> Unit) {
    val label = remember(factor) { zoomLabel(factor) }
    Row(Modifier.clip(CapsuleShape).background(ScrimHud)) {
        if (factor > 1f) IrisIconButton(Icons.Filled.ZoomOut, "Reset video zoom", enabled = enabled, onClick = reset)
        IrisPillButton("Precision zoom", label, enabled, highlight = expanded || factor > 1f,
            icon = Icons.Filled.ZoomIn.takeIf { factor == 1f }, overlay = true, onClick = toggle)
    }
}

private fun zoomLabel(factor: Float) = String.format(Locale.ROOT, "%.2f×", factor)

/** Relative to the selected optical lens. Include the exact endpoint even on fractional ranges. */
internal class ZoomTicks(val limit: Float) {
    private val step = maxOf(.02f, ceil((limit - 1f) / 20f) * .01f)
    val last = ceil((limit - 1f) / step - .0001f).toInt().coerceIn(1, 2000)
    fun ratio(index: Int) = if (index >= last) limit else (1f + index * step).coerceIn(1f, limit)
    fun index(value: Float) = if (value >= limit) last else ((value - 1f) / step).roundToInt().coerceIn(0, last)
    val labels = List(last + 1) { index -> if (index % 10 == 0 || index == last) zoomLabel(ratio(index)) else "" }
}

@Composable
internal fun VideoZoomDial(limit: Float, factor: Float, send: (CameraIntent) -> Unit) {
    val ticks = remember(limit) { ZoomTicks(limit) }
    RulerDial("Video zoom dial", ticks.labels, ticks.index(factor), zoomLabel(factor), majorEvery = 10) {
        send(CameraIntent.SetVideoZoom(ticks.ratio(it)))
    }
}

/** Keep tap-to-meter and tap-to-dismiss intact until a second finger touches the preview. */
@Composable
internal fun Modifier.videoPinch(state: CameraState, send: (CameraIntent) -> Unit): Modifier {
    val limit = state.activeLens?.videoZoomLimit ?: return this
    if (state.mode != CameraMode.VIDEO || state.phase != CameraPhase.STREAMING ||
        !state.liveAdjustments || state.video.switchingTo != null || state.video.settings == null ||
        state.message != null) return this
    val current by rememberUpdatedState(state.video.zoomTarget)
    val dispatch by rememberUpdatedState(send)
    return semantics {
        contentDescription = "Video zoom"
        progressBarRangeInfo = ProgressBarRangeInfo(current, 1f..limit)
        setProgress { value ->
            if (!value.isFinite()) false else {
                dispatch(CameraIntent.SetVideoZoom(value.coerceIn(1f, limit)))
                true
            }
        }
    }.pointerInput(state.selectedKey, limit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var target = current
            var pinch = false
            var moving = false
            var accumulated = 1f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    pinch = true
                    val scale = event.calculateZoom()
                    if (scale.isFinite() && scale > 0f) {
                        accumulated *= scale
                        if (!moving) {
                            val radius = event.calculateCentroidSize(useCurrent = false)
                            moving = abs(accumulated - 1f) * radius > viewConfiguration.touchSlop
                        }
                        if (moving) {
                            // Accumulate against our last input, not asynchronous camera state.
                            // Clamping here also lets the user reverse at a limit immediately.
                            val next = (target * accumulated).coerceIn(1f, limit)
                            accumulated = 1f
                            if (target != next) {
                                target = next
                                dispatch(CameraIntent.SetVideoZoom(next))
                            }
                        }
                    }
                }
                if (pinch) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
}
