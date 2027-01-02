package dev.iris.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraPhase
import dev.iris.camera.CameraState
import dev.iris.camera.ColorProfile
import dev.iris.camera.LensPill
import dev.iris.camera.LensRoute
import dev.iris.camera.VideoPipelineMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/** One selectable optical lens stop inside a unified zoom range (zero hardcoded camera IDs). */
internal data class OpticalZoomStop(
    val key: String,
    val label: String,
    val ratio: Float,
    val digitalLimit: Float,
)

/** Result of mapping a unified display zoom factor to either a lens handoff or digital crop. */
internal sealed interface ZoomRoute {
    data class Digital(val factor: Float) : ZoomRoute
    data class SwitchLens(val key: String, val handoffLocalZoom: Float = 1f) : ZoomRoute
}

private fun LensPill.parseRatio(): Float? =
    label.removeSuffix("×").toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }

/** Find the next wider selectable lens relative to the active lens pill, zero hardcoded IDs. */
internal fun CameraState.widerLensPill(): LensPill? {
    if (mode != CameraMode.VIDEO || video.lensSelectionLocked || video.switchingTo != null) return null
    val currentPill = lensPills.firstOrNull { it.selected } ?: return null
    val currentRatio = currentPill.parseRatio() ?: return null
    return lensPills
        .filter { !it.selected && it.unavailable == null }
        .mapNotNull { pill -> pill.parseRatio()?.let { ratio -> pill to ratio } }
        .filter { (_, ratio) -> ratio < currentRatio - 0.05f }
        .maxByOrNull { (_, ratio) -> ratio }
        ?.first
}

/**
 * Ordered optical zoom stops for the active camera side.
 * Collapses to the active lens only when lens selection is locked or no other lenses share a numeric ratio.
 */
internal fun CameraState.unifiedZoomStops(): List<OpticalZoomStop> {
    if (mode != CameraMode.VIDEO) return emptyList()
    val active = activeLens ?: return emptyList()
    val activeLimit = active.videoZoomLimit ?: 1f
    val currentPill = lensPills.firstOrNull { it.selected }
    val currentRatio = currentPill?.parseRatio()
    if (video.lensSelectionLocked || video.switchingTo != null || currentRatio == null) {
        return listOf(OpticalZoomStop(active.key, currentPill?.label ?: "1×", currentRatio ?: 1f, activeLimit))
    }
    val discovered = lensPills
        .filter { it.selected || it.unavailable == null }
        .mapNotNull { pill ->
            val ratio = pill.parseRatio() ?: return@mapNotNull null
            val limit = map.lenses.firstOrNull { it.key == pill.key }?.videoZoomLimit ?: activeLimit
            OpticalZoomStop(pill.key, pill.label, ratio, maxOf(1f, limit))
        }
        .sortedBy { it.ratio }
        .distinctBy { (it.ratio * 20f).roundToInt() }
    return if (discovered.isEmpty()) {
        listOf(OpticalZoomStop(active.key, currentPill.label, currentRatio, activeLimit))
    } else discovered
}

/**
 * Single-session logical multi-camera zoom range (NativeCamera pattern).
 * Uses hardware CONTROL_ZOOM_RATIO across ultrawide/main/tele with zero camera reopen.
 */
internal fun CameraState.continuousHalZoomRange(): ClosedFloatingPointRange<Float>? {
    if (mode != CameraMode.VIDEO || video.lensSelectionLocked || video.switchingTo != null) return null
    val opt = video.settings?.option ?: return null
    if (opt.pipeline != VideoPipelineMode.CLEAN_GPU || opt.route !is LensRoute.LogicalZoomRatio) return null
    return activeLens?.zoomRatioRange?.takeIf { it.start < it.endInclusive }
}

/** Display zoom expressed in primary-lens equivalents (e.g. 0.60×, 1.00×, 4.80×, 7.20×). */
internal fun effectiveDisplayZoom(
    stops: List<OpticalZoomStop>,
    activeKey: String?,
    localZoom: Float,
    halRange: ClosedFloatingPointRange<Float>? = null,
): Float {
    if (halRange != null) return localZoom.coerceIn(halRange.start, halRange.endInclusive)
    val active = stops.firstOrNull { it.key == activeKey } ?: stops.firstOrNull() ?: return localZoom
    return (active.ratio * localZoom.coerceAtLeast(1f))
}

/**
 * Map a target unified zoom value to the best optical lens or per-lens digital crop.
 * Applies a small deadband around optical boundaries when pinching so lenses never ping-pong.
 */
internal fun routeUnifiedZoom(
    stops: List<OpticalZoomStop>,
    activeKey: String?,
    desiredDisplayZoom: Float,
    hysteresis: Float = 0.03f,
): ZoomRoute? {
    if (stops.isEmpty() || !desiredDisplayZoom.isFinite()) return null
    val activeIndex = stops.indexOfFirst { it.key == activeKey }.takeIf { it >= 0 } ?: 0
    val active = stops[activeIndex]
    val minZoom = stops.first().ratio
    val maxZoom = stops.last().ratio * stops.last().digitalLimit
    val clamped = desiredDisplayZoom.coerceIn(minZoom, maxZoom)

    // Pick the highest optical stop whose ratio is at or below the desired zoom.
    var targetIndex = stops.indexOfLast { it.ratio <= clamped + 0.015f }.coerceAtLeast(0)

    // Apply deadband hysteresis when stepping only one stop from the current lens.
    if (targetIndex == activeIndex + 1 && clamped < stops[targetIndex].ratio * (1f + hysteresis)) {
        targetIndex = activeIndex
    } else if (targetIndex == activeIndex - 1 && clamped > active.ratio * (1f - hysteresis)) {
        targetIndex = activeIndex
    }

    return if (targetIndex != activeIndex) {
        val targetStop = stops[targetIndex]
        val handoffLocal = (clamped / targetStop.ratio).coerceIn(1f, targetStop.digitalLimit)
        ZoomRoute.SwitchLens(targetStop.key, handoffLocal)
    } else {
        ZoomRoute.Digital((clamped / active.ratio).coerceIn(1f, active.digitalLimit))
    }
}

@Composable
internal fun VideoZoomControls(
    displayZoom: Float,
    localFactor: Float,
    enabled: Boolean,
    expanded: Boolean,
    halMode: Boolean = false,
    widerLabel: String? = null,
    switchWider: (() -> Unit)? = null,
    toggle: () -> Unit,
    reset: () -> Unit,
) {
    val label = remember(displayZoom) { zoomLabel(displayZoom) }
    val awayFromBase = if (halMode) abs(displayZoom - 1f) > 0.02f else localFactor > 1.005f
    Row(Modifier.clip(CapsuleShape).background(ScrimHud)) {
        if (awayFromBase) {
            IrisIconButton(Icons.Filled.ZoomOut, "Reset video zoom", enabled = enabled, onClick = reset)
        } else if (!halMode && widerLabel != null && switchWider != null) {
            IrisPillButton("Switch to wider lens", widerLabel, enabled, overlay = true, onClick = switchWider)
        }
        IrisPillButton("Precision zoom", label, enabled, highlight = expanded || awayFromBase,
            icon = Icons.Filled.ZoomIn.takeIf { !awayFromBase }, overlay = true, onClick = toggle)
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

/** Log-spaced unified tick scale spanning all selectable optical lenses plus usable digital range. */
internal class UnifiedZoomTicks(val stops: List<OpticalZoomStop>) {
    val minRatio = stops.first().ratio
    val maxRatio = maxOf(
        stops.last().ratio * minOf(stops.last().digitalLimit, 2.5f),
        stops.last().ratio,
    ).coerceAtLeast(minRatio * 1.1f)
    private val logSpan: Float = ln((maxRatio / minRatio).toDouble()).toFloat()
    val last: Int = (logSpan / 0.025f).roundToInt().coerceIn(24, 160)

    fun ratio(index: Int): Float {
        if (index <= 0) return minRatio
        if (index >= last) return maxRatio
        return (minRatio * exp((logSpan * index / last).toDouble())).toFloat()
    }

    fun index(value: Float): Int {
        val c = value.coerceIn(minRatio, maxRatio)
        return (ln(c / minRatio) / logSpan * last).roundToInt().coerceIn(0, last)
    }

    val labels: List<String> = buildList(last + 1) {
        val stopIndices = stops.associateBy { index(it.ratio) }
        for (i in 0..last) {
            val stop = stopIndices[i]
            when {
                stop != null -> add(stop.label)
                i == last -> add(zoomLabel(maxRatio))
                i % 20 == 0 && stopIndices.keys.none { abs(it - i) <= 4 } -> add(zoomLabel(ratio(i)))
                else -> add("")
            }
        }
    }
}

@Composable
internal fun VideoZoomDial(
    stops: List<OpticalZoomStop>,
    activeKey: String?,
    limit: Float,
    localFactor: Float,
    locked: Boolean,
    halRange: ClosedFloatingPointRange<Float>? = null,
    send: (CameraIntent) -> Unit,
) {
    if (stops.size <= 1 && halRange == null) {
        val ticks = remember(limit) { ZoomTicks(limit) }
        RulerDial("Video zoom dial", ticks.labels, ticks.index(localFactor), zoomLabel(localFactor), majorEvery = 10) {
            send(CameraIntent.SetVideoZoom(ticks.ratio(it)))
        }
        return
    }
    val dialStops = remember(stops, halRange) {
        if (halRange != null && stops.size > 1) {
            stops.map { it.copy(ratio = it.ratio.coerceIn(halRange.start, halRange.endInclusive)) }
        } else if (halRange != null) {
            listOf(
                OpticalZoomStop("min", zoomLabel(halRange.start), halRange.start, 1f),
                OpticalZoomStop("1x", "1×", 1f.coerceIn(halRange.start, halRange.endInclusive), minOf(halRange.endInclusive, 4f)),
            )
        } else stops
    }
    val ticks = remember(dialStops) { UnifiedZoomTicks(dialStops) }
    val active = dialStops.firstOrNull { it.key == activeKey } ?: dialStops.first()
    val display = effectiveDisplayZoom(dialStops, activeKey, localFactor, halRange)
    val isCropped = if (halRange != null) display > dialStops.last().ratio + 0.05f else localFactor > 1.03f
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Quick optical stop pills directly above the continuous dial — works across 0.6×, 1×, 4.8×, etc.
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .clip(CapsuleShape)
                .background(ScrimHud)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            dialStops.forEach { stop ->
                val isSelected = if (halRange != null) abs(display - stop.ratio) < 0.12f * stop.ratio
                    else stop.key == activeKey
                IrisPillButton(
                    title = "Zoom to ${stop.label}",
                    value = stop.label,
                    enabled = !locked,
                    highlight = isSelected,
                    accent = AccentPrimary,
                    overlay = true,
                ) {
                    if (halRange != null) send(CameraIntent.SetVideoZoom(stop.ratio))
                    else if (stop.key == activeKey) send(CameraIntent.SetVideoZoom(1f))
                    else send(CameraIntent.SwitchLens(stop.key))
                }
            }
            if (isCropped) {
                Text(
                    if (halRange != null) "Digital crop" else "Cropped from ${active.label}",
                    modifier = Modifier.padding(horizontal = 8.dp),
                    style = MicroBadge.copy(color = TextSecondary),
                )
            }
        }
        RulerDial("Video zoom dial", ticks.labels, ticks.index(display), zoomLabel(display), majorEvery = 10) { idx ->
            val targetRatio = ticks.ratio(idx)
            if (halRange != null) {
                send(CameraIntent.SetVideoZoom(targetRatio.coerceIn(halRange.start, halRange.endInclusive)))
            } else {
                when (val route = routeUnifiedZoom(dialStops, activeKey, targetRatio, hysteresis = 0f)) {
                    is ZoomRoute.SwitchLens -> send(CameraIntent.SwitchLens(route.key, route.handoffLocalZoom))
                    is ZoomRoute.Digital -> send(CameraIntent.SetVideoZoom(route.factor))
                    null -> Unit
                }
            }
        }
    }
}

/** Keep tap-to-meter and tap-to-dismiss intact until a second finger touches the preview. */
@Composable
internal fun Modifier.videoPinch(state: CameraState, send: (CameraIntent) -> Unit): Modifier {
    val halRange = state.continuousHalZoomRange()
    val limit = state.activeLens?.videoZoomLimit ?: return this
    if (state.mode != CameraMode.VIDEO || state.phase != CameraPhase.STREAMING ||
        !state.liveAdjustments || state.video.switchingTo != null || state.video.settings == null ||
        state.message != null) return this
    val stops = state.unifiedZoomStops()
    val currentLocal by rememberUpdatedState(state.video.zoomTarget)
    val activeKey by rememberUpdatedState(state.selectedKey)
    val currentStops by rememberUpdatedState(stops)
    val currentHal by rememberUpdatedState(halRange)
    val dispatch by rememberUpdatedState(send)
    val minDisplay = halRange?.start ?: stops.firstOrNull()?.ratio ?: 1f
    val maxDisplay = halRange?.endInclusive ?: stops.lastOrNull()?.let { it.ratio * it.digitalLimit } ?: limit
    val displayNow = effectiveDisplayZoom(stops, state.selectedKey, state.video.zoomTarget, halRange)
    return semantics {
        contentDescription = "Video zoom"
        progressBarRangeInfo = ProgressBarRangeInfo(displayNow, minDisplay..maxDisplay)
        setProgress { value ->
            if (!value.isFinite()) false else {
                val hal = currentHal
                if (hal != null) {
                    dispatch(CameraIntent.SetVideoZoom(value.coerceIn(hal.start, hal.endInclusive)))
                    true
                } else {
                    when (val route = routeUnifiedZoom(currentStops, activeKey, value, hysteresis = 0f)) {
                        is ZoomRoute.SwitchLens -> { dispatch(CameraIntent.SwitchLens(route.key, route.handoffLocalZoom)); true }
                        is ZoomRoute.Digital -> { dispatch(CameraIntent.SetVideoZoom(route.factor)); true }
                        null -> false
                    }
                }
            }
        }
    }.pointerInput(state.selectedKey, limit, stops.size, halRange != null) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var displayTarget = effectiveDisplayZoom(currentStops, activeKey, currentLocal, currentHal)
            var pinch = false
            var moving = false
            var switched = false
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
                        val hal = currentHal
                        if (moving && hal != null) {
                            // Continuous single-session CONTROL_ZOOM_RATIO — never closes camera or snaps!
                            val next = (displayTarget * accumulated).coerceIn(hal.start, hal.endInclusive)
                            accumulated = 1f
                            if (next != displayTarget) {
                                displayTarget = next
                                dispatch(CameraIntent.SetVideoZoom(next))
                            }
                        } else if (moving && !switched) {
                            val liveStops = currentStops
                            val lo = liveStops.firstOrNull()?.ratio ?: 1f
                            val hi = liveStops.lastOrNull()?.let { it.ratio * it.digitalLimit } ?: limit
                            val candidate = (displayTarget * accumulated).coerceIn(lo, hi)
                            when (val route = routeUnifiedZoom(liveStops, activeKey, candidate, hysteresis = 0.035f)) {
                                is ZoomRoute.SwitchLens -> {
                                    switched = true
                                    accumulated = 1f
                                    dispatch(CameraIntent.SwitchLens(route.key, route.handoffLocalZoom))
                                }
                                is ZoomRoute.Digital -> {
                                    displayTarget = candidate
                                    accumulated = 1f
                                    dispatch(CameraIntent.SetVideoZoom(route.factor))
                                }
                                null -> Unit
                            }
                        }
                    }
                }
                if (pinch) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
}
