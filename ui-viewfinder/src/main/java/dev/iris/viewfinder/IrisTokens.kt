package dev.iris.viewfinder

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

internal val BgCanvas = Color(0xFF000000)
internal val Surface1 = Color(0xFF0E1114)
internal val Surface2 = Color(0xFF171C22)
internal val Surface3 = Color(0xFF222933)
internal val ScrimHud = Color(0xCC000000)
internal val BorderSubtle = Color(0xFF262E38)
internal val BorderStrong = Color(0xFF3A4554)
internal val TextPrimary = Color(0xFFF4F7FA)
internal val TextSecondary = Color(0xFF9AA6B5)
internal val TextDisabled = Color(0xFF55606E)
internal val AccentPrimary = Color(0xFF2CE0C8)
internal val AccentPrimaryContainer = Color(0xFF143633)
internal val AccentManual = Color(0xFFF2B63D)
internal val AccentManualContainer = Color(0xFF332710)
internal val AccentRecord = Color(0xFFFF3B4E)
internal val AccentRecordContainer = Color(0xFF3A1419)
internal val SpectrumCool = Color(0xFF74B9FF)
internal val SpectrumWarm = Color(0xFFFFBE6B)
internal val SpectrumGreen = Color(0xFF4CD98B)
internal val SpectrumMagenta = Color(0xFFD96BFF)

internal val bundledLutPalettes = mapOf(
    "Classic Film" to listOf(0xFF202D37, 0xFF987358, 0xFFF4E4BC),
    "Slide Chrome" to listOf(0xFF132D55, 0xFF489595, 0xFFFFBC70),
    "2012 Digital" to listOf(0xFF272343, 0xFF907BB1, 0xFFEDF4FA),
    "Apple Log → 709" to listOf(0xFF101317, 0xFF727D78, 0xFFF9F8F3),
    "Film Warm" to listOf(0xFF41241B, 0xFFC1704A, 0xFFFFEDBF),
    "Cinema Subtle" to listOf(0xFF103032, 0xFF669191, 0xFFF3DBC9),
).mapValues { (_, colors) -> colors.map { Color(it) } }

internal val RadiusPill = 999.dp
internal val RadiusControl = 12.dp
internal val RadiusSheet = 24.dp
internal val SheetTitle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)
internal val BodyRow = SheetTitle.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp)
internal val ChipLabel = SheetTitle.copy(fontSize = 12.sp, lineHeight = 16.sp)
internal val TelemetryMono = TextStyle(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum",
    fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
internal val SectionLabel = TelemetryMono.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 0.08.em)
internal val DialReadout = TelemetryMono.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp)
internal val MicroBadge = TelemetryMono.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 12.sp)

internal fun tonalContainer(accent: Color) = when (accent) {
    AccentManual -> AccentManualContainer
    AccentRecord -> AccentRecordContainer
    else -> AccentPrimaryContainer
}
