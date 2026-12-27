package dev.iris.viewfinder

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
        modifier = Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (active != null) key(lens.key, active) {
            Adjustment(active, lens, controls, capture, send)
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (tab in tabs) {
                val label = if (tab == Tab.SS) shutterTab(controls.exposureTimeNs, capture?.exposureTimeNs) else tab.name
                IrisSegmentItem(
                    label = label,
                    selected = tab == active,
                    enabled = tab != Tab.EV || !controls.manualExposure,
                    minWidthDp = 48,
                    compact = true,
                ) { selected = if (active == tab) null else tab }
            }
            if (ae || af) {
                val locked = (ae && controls.aeLocked) || (af && controls.afLocked)
                val modes = if (ae && af) "AE/AF" else if (ae) "AE" else "AF"
                IrisSegmentItem(
                    label = if (locked) "$modes LOCKED" else "$modes LOCK",
                    selected = locked,
                    compact = true,
                ) { send(CameraIntent.SetLocks(ae && !locked, af && !locked)) }
            }
        }
        Hairline()
    }
}

internal fun shutterTab(requested: Long?, preview: Long?): String =
    if (requested != null && preview != null && preview > 0 && requested > preview * 1.05)
        "SS " + requested.shutter() else "SS"

private fun Long.shutterLabel(): String {
    if (this >= 1_000_000_000L) return BigDecimal.valueOf(this, 9).stripTrailingZeros().toPlainString() + "″"
    val denominator = 1e9 / this
    return if (denominator < 10) "1/${((denominator * 10).roundToInt() / 10f).short()}"
    else "1/${denominator.roundToLong()}"
}

private fun Float.focusLabel(): String {
    if (this == 0f) return "∞"
    val precision = when {
        this < 0.01f -> 5
        this < 1f -> 3
        else -> 2
    }
    return BigDecimal.valueOf(toDouble()).setScale(precision, java.math.RoundingMode.HALF_UP)
        .stripTrailingZeros().toPlainString() + " D"
}

@Composable
private fun Adjustment(
    tab: Tab,
    lens: LensCapabilities,
    c: ManualControls,
    actual: CaptureTelemetry?,
    send: (CameraIntent) -> Unit,
) {
    var tint by remember { mutableStateOf(false) }
    val ticks = lens.detents
    val name = when (tab) {
        Tab.ISO -> "ISO"
        Tab.SS -> "Shutter speed"
        Tab.MF -> "Manual focus"
        Tab.WB -> if (tint) "Tint" else "White balance"
        Tab.EV -> "Exposure compensation"
    }
    val stops: List<Number>
    val requested: Number?
    val measured: Number?
    val reset: CameraIntent.Control
    val change: (Number) -> CameraIntent.Control
    val format: (Number) -> String
    when (tab) {
        Tab.ISO -> {
            stops = ticks.iso; requested = c.iso; measured = actual?.iso
            reset = CameraIntent.SetIso(null); change = { CameraIntent.SetIso(it.toInt()) }
            format = { it.toString() }
        }
        Tab.SS -> {
            stops = ticks.shutterNs; requested = c.exposureTimeNs; measured = actual?.exposureTimeNs
            reset = CameraIntent.SetShutter(null); change = { CameraIntent.SetShutter(it.toLong()) }
            format = { it.toLong().shutterLabel() }
        }
        Tab.MF -> {
            stops = ticks.focus; requested = c.focusDistance; measured = actual?.focusDistance?.takeIf { it.isFinite() }
            reset = CameraIntent.SetFocus(null); change = { CameraIntent.SetFocus(it.toFloat()) }
            format = { it.toFloat().focusLabel() }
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
            format = { if (tint) it.toString() else "$it K" }
        }
        Tab.EV -> {
            stops = ticks.ev; requested = c.evSteps; measured = null
            reset = CameraIntent.SetEv(0); change = { CameraIntent.SetEv(it.toInt()) }
            format = { it.toInt().ev(lens.aeCompensationStep) }
        }
    }
    if (stops.isEmpty()) return
    val labels = remember(lens, tab, tint) {
        val nominal = stops.map(format)
        nominal.mapIndexed { i, label ->
            when {
                label != nominal.getOrNull(i - 1) && label != nominal.getOrNull(i + 1) -> label
                tab == Tab.SS -> "${stops[i]} ns"
                tab == Tab.MF -> "${stops[i]} D"
                else -> label
            }
        }
    }
    val value = requested ?: measured ?: stops.first()
    val index = stops.indices.minBy { abs(stops[it].toDouble() - value.toDouble()) }
    val held = (tab == Tab.ISO || tab == Tab.SS) && c.manualExposure && requested == null
    val display = when {
        held -> "HELD"
        requested == null -> "AUTO"
        requested == stops[index] -> labels[index]
        else -> format(requested)
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tab == Tab.WB && ticks.tint.isNotEmpty()) {
            IrisSegmentedTrack {
                IrisSegmentItem("K", !tint, compact = true, minWidthDp = 36) { tint = false }
                IrisSegmentItem("Tint", tint, compact = true, minWidthDp = 44) { tint = true }
            }
        } else {
            Text(
                text = tab.name,
                style = MaterialTheme.typography.labelSmall.copy(color = Bench.InkMuted, letterSpacing = 1.6.sp),
            )
        }
        Text(
            text = display,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            style = MaterialTheme.typography.bodySmall.copy(
                color = Bench.Brass,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            ),
        )
        val isAuto = (!held && requested == null) || (tab == Tab.EV && c.evSteps == 0)
        IrisPillButton(
            title = if (tab == Tab.EV) "ZERO" else "AUTO",
            value = if (tab == Tab.EV) "ZERO" else "AUTO",
            enabled = true,
            highlight = isAuto,
        ) { send(reset) }
    }
    val major = if (tab == Tab.ISO || tab == Tab.SS || tab == Tab.EV) 3 else 5
    RulerDial(name, labels, index, display, major) { send(change(stops[it])) }
}
