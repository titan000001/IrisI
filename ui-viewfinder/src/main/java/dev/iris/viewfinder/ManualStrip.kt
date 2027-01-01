package dev.iris.viewfinder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CaptureTelemetry
import dev.iris.camera.LensCapabilities
import dev.iris.camera.ManualControls
import dev.iris.camera.WhiteBalance
import dev.iris.viewfinder.FinderPanel.Manual as Tab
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
    if (compact) return "$exposure\nFocus ${focusDistance?.focusDistanceLabel() ?: "—"}  ·  WB ${awbMode ?: "—"}\n" +
        "AE lock ${aeLocked.lockState()}  ·  AF lock ${afLocked.lockState()}"
    val rggb = gains?.run { "${red.short()} ${greenEven.short()} ${greenOdd.short()} ${blue.short()}" }
    return "$exposure\n" +
        "Focus ${focusDistance?.focusDistanceLabel() ?: "—"}  ·  AF ${afState ?: "—"}\n" +
        "WB ${awbMode ?: "—"}  ·  RGGB ${rggb ?: "—"}\n" +
        "AE lock ${aeLocked.lockState()}  ·  AF lock ${afLocked.lockState()}"
}

@Composable
internal fun ManualStrip(
    lens: LensCapabilities,
    selected: Tab?,
    select: (FinderPanel) -> Unit,
    controls: ManualControls,
    capture: CaptureTelemetry?,
    gpuAvailable: Boolean = false,
    peakingActive: Boolean = false,
    send: (CameraIntent) -> Unit,
) {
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
    val hasLock = lens.supportsAeLock || lens.supportsAfLock
    if (tabs.isEmpty() && !hasLock) return Spacer(Modifier.height(62.dp))
    val active = selected?.takeIf { it in tabs && (it != Tab.EV || !controls.manualExposure) }
    val strip: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp).selectableGroup()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IrisSegmentedTrack(Modifier.fillMaxWidth(), fill = ScrimHud) {
                for (tab in tabs) {
                    val purpose = when (tab) {
                        Tab.ISO -> "ISO sensitivity"
                        Tab.SS -> "Shutter speed"
                        Tab.MF -> "Manual focus"
                        Tab.WB -> "White balance"
                        Tab.EV -> "Exposure compensation"
                    }
                    val manual = when (tab) {
                        Tab.ISO -> controls.iso != null
                        Tab.SS -> controls.exposureTimeNs != null
                        Tab.MF -> controls.focusDistance != null
                        Tab.WB -> controls.whiteBalance != null
                        Tab.EV -> controls.evSteps != 0
                    }
                    val tabIcon = when (tab) {
                        Tab.ISO -> IrisIcons.IsoBadge
                        Tab.SS -> IrisIcons.ShutterDial
                        Tab.MF -> IrisIcons.FocusPeaking
                        Tab.WB -> IrisIcons.WbSun
                        Tab.EV -> IrisIcons.EvBadge
                    }
                    IrisSegmentItem(
                        label = tab.name,
                        icon = tabIcon,
                        description = purpose,
                        stateLabel = if (tab == Tab.SS) shutterTab(controls.exposureTimeNs, capture?.exposureTimeNs) else null,
                        modifier = Modifier.weight(1f),
                        selected = tab == active,
                        enabled = tab != Tab.EV || !controls.manualExposure,
                        minWidthDp = 48,
                        compact = true,
                        manual = manual,
                    ) { select(tab) }
                }
                if (hasLock) {
                    val locked = (ae && controls.aeLocked) || (af && controls.afLocked)
                    val isLockAvailable = ae || af
                    val modes = when {
                        ae && af -> "AE/AF"
                        ae -> "AE"
                        af -> "AF"
                        lens.supportsAeLock && lens.supportsAfLock -> "AE/AF"
                        lens.supportsAeLock -> "AE"
                        else -> "AF"
                    }
                    IrisSegmentItem(
                        label = if (modes == "AE/AF") "LOCK" else modes,
                        enabled = isLockAvailable,
                        description = "$modes lock",
                        stateLabel = when {
                            !isLockAvailable -> "Unavailable in manual mode"
                            locked -> "Locked"
                            else -> "Unlocked"
                        },
                        modifier = Modifier.weight(1f),
                        icon = if (locked) IrisIcons.FocusLock else IrisIcons.FocusUnlock,
                        selected = locked,
                        compact = true,
                        accent = AccentManual,
                    ) { send(CameraIntent.SetLocks(ae && !locked, af && !locked)) }
                }
            }
        }
    }
    if (active == null) strip() else {
        Adjustment(active, lens, controls, capture, gpuAvailable, peakingActive, send, strip)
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
    if (!isFinite() || this < 0f) return "—"
    if (this == 0f) return "∞"
    // Three significant figures keep adjacent close-focus detents distinct.
    return BigDecimal.valueOf(1.0 / this).round(java.math.MathContext(3, java.math.RoundingMode.HALF_UP))
        .stripTrailingZeros().toPlainString() + "m"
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
    strip: @Composable () -> Unit,
) {
    val ticks = lens.detents
    var tint by remember(lens.key, tab) { mutableStateOf(false) }
    var tempPeaking by remember(lens.key, tab) { mutableStateOf(false) }
    val name = when (tab) {
        Tab.MF -> "Manual focus"
        Tab.WB -> if (tint) "Tint" else "White balance"
        Tab.EV -> "Exposure compensation"
        Tab.ISO -> "ISO sensitivity"
        Tab.SS -> "Shutter speed"
    }
    val stops: List<Number>
    val requested: Number?
    val measured: Number?
    val reset: CameraIntent.Control
    val change: (Number) -> CameraIntent.Control
    val format: (Number) -> String
    val accent = AccentPrimary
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
            format = { it.toFloat().focusDistanceLabel() }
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
        }
        Tab.EV -> {
            stops = ticks.ev; requested = c.evSteps; measured = null
            reset = CameraIntent.SetEv(0); change = { CameraIntent.SetEv(it.toInt()) }
            format = { it.toInt().ev(lens.aeCompensationStep) }
        }
    }
    if (stops.isEmpty()) return
    val labels = remember(lens, tab, tint) { stops.map(format) }
    val value = requested ?: measured ?: stops.first()
    val index = stops.indices.minBy { abs(stops[it].toDouble() - value.toDouble()) }
    val exposure = tab == Tab.ISO || tab == Tab.SS
    val held = exposure && c.manualExposure && requested == null
    val display = when {
        exposure && requested == null -> listOfNotNull(if (held) "HELD" else "AUTO", measured?.let(format)).joinToString(" ")
        tab == Tab.EV -> if (c.evSteps == 0) "0 EV" else "${format(requested ?: 0)} EV"
        requested == null -> "AUTO"
        requested == stops[index] -> labels[index]
        else -> format(requested)
    }
    val isAuto = (requested == null && !held) || (tab == Tab.EV && c.evSteps == 0)

    IrisDockedTray(manual = true) {
        // Header strip with active value and reset/mode toggle
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (tab == Tab.WB && ticks.tint.isNotEmpty()) {
                IrisSegmentedTrack {
                    IrisSegmentItem("K", !tint, compact = true, minWidthDp = 36, accent = AccentPrimary) { tint = false }
                    IrisSegmentItem("TINT", tint, compact = true, minWidthDp = 44, accent = AccentPrimary) { tint = true }
                }
            } else {
                Text(
                    text = tab.name,
                    modifier = Modifier.weight(0.9f),
                    style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, letterSpacing = 1.2.sp),
                )
            }
            Text(
                text = display,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                style = DialReadout.copy(color = if (isAuto || held) TextPrimary else AccentManual,
                    textAlign = TextAlign.Center),
            )
            IrisPillButton(
                title = when {
                    tab == Tab.EV -> "Reset EV to zero"
                    else -> "Reset $name to Auto"
                },
                value = if (tab == Tab.EV) "ZERO" else "AUTO",
                enabled = !held,
                highlight = isAuto,
                accent = accent,
            ) { send(reset) }
        }

        // White balance presets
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
            if (tint) listOf(SpectrumGreen, Surface3, SpectrumMagenta)
            else listOf(SpectrumCool, TextPrimary, SpectrumWarm)
        } else null

        val centerBadge: @Composable () -> Unit = {
            when (tab) {
                Tab.EV -> Text("EV", style = ChipLabel, color = if (isAuto) TextSecondary else AccentManual)

                Tab.MF -> SquircleHudButton(
                    icon = if (c.afLocked) IrisIcons.FocusLock else IrisIcons.FocusUnlock,
                    description = when {
                        c.focusDistance != null -> "Return to autofocus"
                        c.afLocked -> "Unlock focus"
                        else -> "Lock focus"
                    },
                    active = c.afLocked || c.focusDistance != null,
                    enabled = lens.supportsAfLock || c.focusDistance != null,
                    accent = AccentManual,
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
                        color = if (c.whiteBalance != null) accent else TextSecondary,
                        letterSpacing = 1.6.sp,
                    ),
                )

                Tab.ISO, Tab.SS -> SquircleHudButton(
                    icon = IrisIcons.ShutterDial,
                    description = "Reset ISO and shutter to Auto",
                    active = c.manualExposure,
                    size = 44.dp,
                    accent = accent,
                ) {
                    send(CameraIntent.SetIso(null))
                    send(CameraIntent.SetShutter(null))
                }
            }
        }

        RotaryArcDial(
            name = name,
            labels = labels,
            index = index,
            description = display,
            accent = accent,
            majorCount = if (tab == Tab.SS) 3 else 5,
            zeroIndex = zeroIdx,
            filledTrack = tab == Tab.MF || exposure,
            trackGradient = wbGradient,
            centerBadge = centerBadge,
            strip = strip,
            kelvin = if (tab == Tab.WB && !tint) c.whiteBalance?.kelvin else null,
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
