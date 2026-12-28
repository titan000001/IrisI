package dev.iris.viewfinder

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CaptureTelemetry
import dev.iris.camera.LensCapabilities
import dev.iris.camera.ManualControls
import dev.iris.camera.WhiteBalance
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private fun Float.short() = if (isFinite()) ((this * 100).roundToInt() / 100f).toString().removeSuffix(".0") else "—"
internal fun Long.shutter() = when {
    this <= 0 -> "—"
    this < 100_000_000L -> "1/${(1e9 / this).roundToLong()}s"
    else -> "${(this / 1e9f).short()}s"
}

internal fun Long.exposingLabel() = String.format(Locale.ROOT, "EXPOSING %.1fs…", this / 1e9)

private fun Int.ev(step: Float?) = if (step == null) "$this steps" else
    (if (this > 0) "+" else "") + (this * step).short()

private fun Boolean?.lockState() = when (this) {
    true -> "ON"
    false -> "OFF"
    null -> "—"
}

internal fun CaptureTelemetry.readout(step: Float?, compact: Boolean = false): String {
    val exposure = "ISO ${iso ?: "—"}  ·  ${exposureTimeNs?.shutter() ?: "—"}  ·  EV ${evSteps?.ev(step) ?: "—"}"
    if (compact) return "$exposure\nFocus ${focusDistance?.short() ?: "—"}  ·  WB ${awbMode ?: "—"}\n" +
        "AE lock ${aeLocked.lockState()}  ·  AF lock ${afLocked.lockState()}"
    val rggb = gains?.run { "${red.short()} ${greenEven.short()} ${greenOdd.short()} ${blue.short()}" }
    return "$exposure\n" +
        "Focus ${focusDistance?.short() ?: "—"}  ·  AF ${afState ?: "—"}\n" +
        "WB ${awbMode ?: "—"}  ·  RGGB ${rggb ?: "—"}\n" +
        "AE lock ${aeLocked.lockState()}  ·  AF lock ${afLocked.lockState()}"
}

private enum class Tab { ISO, SS, MF, WB, EV }

@Composable
internal fun ManualStrip(
    lens: LensCapabilities,
    controls: ManualControls,
    capture: CaptureTelemetry?,
    gpuAvailable: Boolean = false,
    peakingActive: Boolean = false,
    send: (CameraIntent) -> Unit,
) {
    var selected by remember(lens.key) { mutableStateOf<Tab?>(null) }
    val tabs = remember(lens) {
        buildList {
            val ticks = lens.detents
            if (ticks.iso.isNotEmpty()) add(Tab.ISO)
            if (ticks.shutterNs.isNotEmpty()) add(Tab.SS)
            if (ticks.focus.isNotEmpty()) add(Tab.MF)
            if (ticks.kelvin.isNotEmpty()) add(Tab.WB)
            if (ticks.ev.isNotEmpty()) add(Tab.EV)
        }
    }
    val ae = lens.supportsAeLock && !controls.manualExposure
    val af = lens.supportsAfLock && controls.focusDistance == null
    if (tabs.isEmpty() && !ae && !af) return
    val active = selected?.takeIf { it in tabs && (it != Tab.EV || !controls.manualExposure) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            visible = active != null,
            enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut(),
        ) {
            if (active != null) {
                key(lens.key, active == Tab.ISO || active == Tab.SS, active) {
                    Adjustment(active, lens, controls, capture, gpuAvailable, peakingActive, send)
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .selectableGroup()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IrisSegmentedTrack {
                for (tab in tabs) {
                    val label = if (tab == Tab.SS) shutterTab(controls.exposureTimeNs, capture?.exposureTimeNs) else tab.name
                    val accent = when (tab) {
                        Tab.ISO, Tab.EV -> IrisPalette.Amber
                        Tab.WB -> IrisPalette.Violet
                        Tab.SS, Tab.MF -> IrisPalette.Cyan
                    }
                    IrisSegmentItem(
                        label = label,
                        selected = tab == active,
                        enabled = tab != Tab.EV || !controls.manualExposure,
                        minWidthDp = 46,
                        compact = true,
                        accent = accent,
                    ) { selected = if (active == tab) null else tab }
                }
                if (ae || af) {
                    val locked = (ae && controls.aeLocked) || (af && controls.afLocked)
                    val modes = if (ae && af) "AE/AF" else if (ae) "AE" else "AF"
                    IrisSegmentItem(
                        label = if (locked) "$modes LCK" else "LOCK",
                        icon = if (locked) IrisIcons.FocusLock else IrisIcons.FocusUnlock,
                        selected = locked,
                        compact = true,
                        accent = IrisPalette.Amber,
                    ) { send(CameraIntent.SetLocks(ae && !locked, af && !locked)) }
                }
            }
        }
    }
}

internal fun shutterTab(requested: Long?, preview: Long?): String =
    if (requested != null && preview != null && preview > 0 && requested > preview * 1.05)
        "SS " + requested.shutter() else "SS"

internal fun Long.shutterLabel(): String {
    if (this >= 1_000_000_000L) {
        val rounded = (this / 1e8).roundToLong()
        return BigDecimal.valueOf(rounded, 1).stripTrailingZeros().toPlainString() + "s"
    }
    val denominator = 1e9 / this
    return if (denominator < 10) "1/${((denominator * 10).roundToInt() / 10f).short()}"
    else "1/${denominator.roundToLong()}"
}

private fun Float.focusDistanceLabel(): String {
    if (this <= 0.001f) return "∞"
    val meters = 1f / this
    return when {
        meters >= 5f -> "${meters.roundToInt()}m"
        meters >= 1f -> "${((meters * 10).roundToInt() / 10f).short()}m"
        else -> "${((meters * 100).roundToInt() / 100f).short()}m"
    }
}

@Composable
private fun Adjustment(
    tab: Tab,
    lens: LensCapabilities,
    c: ManualControls,
    actual: CaptureTelemetry?,
    gpuAvailable: Boolean,
    peakingActive: Boolean,
    send: (CameraIntent) -> Unit,
) {
    val ticks = lens.detents
    // Dual concentric ISO / Shutter wheel when tapping ISO or SS
    if (tab == Tab.ISO || tab == Tab.SS) {
        val isoStops = ticks.iso
        val shutterStops = ticks.shutterNs
        val isoValue = c.iso ?: actual?.iso ?: isoStops.firstOrNull() ?: 100
        val isoIdx = if (isoStops.isEmpty()) 0 else isoStops.indices.minBy { abs(isoStops[it] - isoValue) }
        val shutValue = c.exposureTimeNs ?: actual?.exposureTimeNs ?: shutterStops.firstOrNull() ?: 16_666_667L
        val shutIdx = if (shutterStops.isEmpty()) 0 else shutterStops.indices.minBy { abs(shutterStops[it] - shutValue) }
        val isoDisp = when {
            c.manualExposure && c.iso == null -> "HELD"
            c.iso == null -> "AUTO"
            else -> c.iso.toString()
        }
        val shutDisp = when {
            c.manualExposure && c.exposureTimeNs == null -> "HELD"
            c.exposureTimeNs == null -> "AUTO"
            else -> c.exposureTimeNs!!.shutterLabel()
        }
        DualExposureWheel(
            isoStops = isoStops,
            isoIndex = isoIdx,
            shutterStops = shutterStops,
            shutterIndex = shutIdx,
            isoLabel = isoDisp,
            shutterLabel = shutDisp,
            formatIso = { it.toString() },
            formatShutter = { it.shutterLabel() },
            onIsoSelect = { send(CameraIntent.SetIso(it)) },
            onShutterSelect = { send(CameraIntent.SetShutter(it)) },
            onResetClick = {
                send(CameraIntent.SetIso(null))
                send(CameraIntent.SetShutter(null))
            },
        )
        return
    }

    var tint by remember { mutableStateOf(false) }
    var tempPeaking by remember { mutableStateOf(false) }
    val name = when (tab) {
        Tab.MF -> "Manual focus"
        Tab.WB -> if (tint) "Tint" else "White balance"
        Tab.EV -> "Exposure compensation"
        else -> tab.name
    }
    val stops: List<Number>
    val requested: Number?
    val measured: Number?
    val reset: CameraIntent.Control
    val change: (Number) -> CameraIntent.Control
    val format: (Number) -> String
    val accent: Color
    when (tab) {
        Tab.MF -> {
            stops = ticks.focus; requested = c.focusDistance; measured = actual?.focusDistance?.takeIf { it.isFinite() }
            reset = CameraIntent.SetFocus(null); change = { CameraIntent.SetFocus(it.toFloat()) }
            format = { it.toFloat().focusDistanceLabel() }
            accent = IrisPalette.Cyan
        }
        Tab.WB -> {
            val wb = c.whiteBalance ?: WhiteBalance(5500.coerceIn(ticks.kelvin.first(), ticks.kelvin.last()))
            stops = if (tint) ticks.tint else ticks.kelvin
            requested = c.whiteBalance?.let { if (tint) it.tint else it.kelvin }
            measured = if (tint) wb.tint else wb.kelvin
            reset = CameraIntent.SetWhiteBalance(null)
            change = {
                val next = if (tint) wb.copy(tint = it.toInt()) else wb.copy(kelvin = it.toInt())
                CameraIntent.SetWhiteBalance(next)
            }
            format = { if (tint) it.toString() else "${it}K" }
            accent = if (tint) IrisPalette.Violet else IrisPalette.Amber
        }
        Tab.EV -> {
            stops = ticks.ev; requested = c.evSteps; measured = null
            reset = CameraIntent.SetEv(0); change = { CameraIntent.SetEv(it.toInt()) }
            format = { it.toInt().ev(lens.aeCompensationStep) }
            accent = IrisPalette.Amber
        }
        else -> return
    }
    if (stops.isEmpty()) return
    val labels = remember(lens, tab, tint) {
        val nominal = stops.map(format)
        nominal.mapIndexed { i, label ->
            when {
                label != nominal.getOrNull(i - 1) && label != nominal.getOrNull(i + 1) -> label
                tab == Tab.MF -> "${BigDecimal.valueOf(stops[i].toFloat().toDouble()).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()}D"
                else -> label
            }
        }
    }
    val value = requested ?: measured ?: stops.first()
    val index = stops.indices.minBy { abs(stops[it].toDouble() - value.toDouble()) }
    val display = when {
        tab == Tab.EV -> if (c.evSteps == 0) "0 EV" else "${format(requested ?: 0)} EV"
        requested == null -> "AUTO"
        requested == stops[index] -> labels[index]
        else -> format(requested)
    }
    val isAuto = requested == null || (tab == Tab.EV && c.evSteps == 0)

    Column(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // Header strip with active value and reset/mode toggle
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (tab == Tab.WB && ticks.tint.isNotEmpty()) {
                IrisSegmentedTrack {
                    IrisSegmentItem("K", !tint, compact = true, minWidthDp = 36, accent = IrisPalette.Amber) { tint = false }
                    IrisSegmentItem("TINT", tint, compact = true, minWidthDp = 44, accent = IrisPalette.Violet) { tint = true }
                }
            } else {
                Text(
                    text = tab.name,
                    style = MaterialTheme.typography.labelSmall.copy(color = IrisPalette.InkMuted, letterSpacing = 1.2.sp),
                )
            }
            Text(
                text = display,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
            )
            IrisPillButton(
                title = if (tab == Tab.EV) "ZERO" else "AUTO",
                value = if (tab == Tab.EV) "ZERO" else "AUTO",
                enabled = true,
                highlight = isAuto,
                accent = accent,
            ) { send(reset) }
        }

        // WB Preset Icon Arch
        if (tab == Tab.WB && !tint && ticks.kelvin.isNotEmpty()) {
            val minK = ticks.kelvin.first()
            val maxK = ticks.kelvin.last()
            val curK = c.whiteBalance?.kelvin
            val nodes = listOf(
                WbPresetNode("AWB", null, null, enabled = true, selected = curK == null),
                WbPresetNode("Tungsten 3200K", IrisIcons.WbTungsten, 3200, enabled = 3200 in minK..maxK, selected = curK != null && abs(curK - 3200) < 250),
                WbPresetNode("Fluorescent 4000K", IrisIcons.WbFluorescent, 4000, enabled = 4000 in minK..maxK, selected = curK != null && abs(curK - 4000) < 250),
                WbPresetNode("Daylight 5500K", IrisIcons.WbSun, 5500, enabled = 5500 in minK..maxK, selected = curK != null && abs(curK - 5500) < 250),
                WbPresetNode("Cloudy 6500K", IrisIcons.WbCloud, 6500, enabled = 6500 in minK..maxK, selected = curK != null && abs(curK - 6500) < 250),
            )
            WhiteBalancePresetArc(nodes) { targetK ->
                if (targetK == null) {
                    send(CameraIntent.SetWhiteBalance(null))
                } else {
                    val currentTint = c.whiteBalance?.tint ?: 0
                    send(CameraIntent.SetWhiteBalance(WhiteBalance(targetK.coerceIn(minK, maxK), currentTint)))
                }
            }
        }

        val zeroIdx = if (tab == Tab.EV) stops.indexOfFirst { it.toInt() == 0 }.takeIf { it >= 0 } else null
        val wbGradient = if (tab == Tab.WB) {
            if (tint) listOf(Color(0xFF39D98A), Color(0xFF282D38), Color(0xFFD96BD9))
            else listOf(Color(0xFF60A5FA), Color(0xFFF1F5F9), Color(0xFFFFB84D))
        } else null

        val centerBadge: @Composable () -> Unit = {
            when (tab) {
                Tab.EV -> SquircleHudButton(
                    icon = IrisIcons.EvBadge,
                    description = "Reset EV to zero",
                    active = c.evSteps != 0,
                    accent = IrisPalette.Amber,
                    size = 40.dp,
                ) { send(CameraIntent.SetEv(0)) }

                Tab.MF -> SquircleHudButton(
                    icon = if (c.afLocked) IrisIcons.FocusLock else IrisIcons.FocusUnlock,
                    description = if (c.afLocked) "Unlock focus" else "Lock focus",
                    active = c.afLocked || c.focusDistance != null,
                    enabled = lens.supportsAfLock || c.focusDistance != null,
                    accent = IrisPalette.Amber,
                    size = 40.dp,
                ) {
                    if (c.focusDistance != null) {
                        send(CameraIntent.SetFocus(null))
                    } else if (lens.supportsAfLock) {
                        send(CameraIntent.SetLocks(afLocked = !c.afLocked))
                    }
                }

                Tab.WB -> Text(
                    text = if (tint) "TINT" else "WB",
                    style = MaterialTheme.typography.labelLarge.copy(
                        color = if (c.whiteBalance != null) accent else IrisPalette.InkMuted,
                        letterSpacing = 1.6.sp,
                    ),
                )

                else -> {}
            }
        }

        RotaryArcDial(
            name = name,
            labels = labels,
            index = index,
            description = display,
            accent = accent,
            majorCount = if (tab == Tab.EV) 5 else 5,
            zeroIndex = zeroIdx,
            filledTrack = tab == Tab.MF,
            trackGradient = wbGradient,
            centerBadge = centerBadge,
            onDragActive = if (tab == Tab.MF && gpuAvailable) { active ->
                if (active && !peakingActive) {
                    tempPeaking = true
                    send(CameraIntent.SetFocusPeaking(true))
                } else if (!active && tempPeaking) {
                    tempPeaking = false
                    send(CameraIntent.SetFocusPeaking(false))
                }
            } else null,
        ) { send(change(stops[it])) }
    }
}
