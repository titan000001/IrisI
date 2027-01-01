package dev.iris.viewfinder

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// Human-iris palette: obsidian pupil (#000000), cerulean-teal stroma, warm hazel collarette ring.
internal val BgCanvas = Color(0xFF000000)
internal val Surface1 = Color(0xFF0E1013)
internal val Surface2 = Color(0xFF171B20)
internal val Surface3 = Color(0xFF222830)
internal val ScrimHud = Color(0xC2050709)
internal val BorderSubtle = Color(0x1EFFFFFF)
internal val BorderStrong = Color(0x38FFFFFF)
internal val TextPrimary = Color(0xFFF4F6F8)
internal val TextSecondary = Color(0xFF9EA6B0)
internal val TextDisabled = Color(0xFF535A63)
internal val AccentPrimary = Color(0xFF3EB8C8)          // Luminous cerulean-teal iris blue
internal val AccentPrimaryContainer = Color(0xFF0F272B) // Deep iris stroma tint
internal val AccentManual = Color(0xFFD9A441)           // Warm golden-hazel iris collarette
internal val AccentManualContainer = Color(0xFF2A2110)  // Deep hazel ring tint
internal val AccentRecord = Color(0xFFFF453A)           // Cinema red recording indicator
internal val AccentRecordContainer = Color(0xFF331513)
internal val SpectrumCool = Color(0xFF5FB8E8)
internal val SpectrumWarm = Color(0xFFE0A95B)
internal val SpectrumGreen = Color(0xFF4AD098)
internal val SpectrumMagenta = Color(0xFFD377F2)

internal val bundledLutPalettes = mapOf(
    "Classic Film" to listOf(0xFF202D37, 0xFF987358, 0xFFF4E4BC),
    "Slide Chrome" to listOf(0xFF132D55, 0xFF489595, 0xFFFFBC70),
    "2012 Digital" to listOf(0xFF272343, 0xFF907BB1, 0xFFEDF4FA),
    "Apple Log → 709" to listOf(0xFF101317, 0xFF727D78, 0xFFF9F8F3),
    "Film Warm" to listOf(0xFF41241B, 0xFFC1704A, 0xFFFFEDBF),
    "Cinema Subtle" to listOf(0xFF103032, 0xFF669191, 0xFFF3DBC9),
).mapValues { (_, colors) -> colors.map { Color(it) } }

// Circular / aperture geometry tokens used consistently across the entire UI.
internal val RadiusPill = 999.dp
internal val RadiusControl = 22.dp
internal val RadiusSheet = 30.dp
internal val SheetTitle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.SemiBold,
    fontSize = 19.sp,
    lineHeight = 24.sp,
    letterSpacing = (-0.2).sp,
)
internal val BodyRow = SheetTitle.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.sp)
internal val ChipLabel = SheetTitle.copy(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp)
internal val TelemetryMono = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    lineHeight = 16.sp,
)
internal val SectionLabel = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.SemiBold,
    fontSize = 11.sp,
    lineHeight = 14.sp,
    letterSpacing = 0.08.em,
)
internal val DialReadout = TelemetryMono.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp)
internal val MicroBadge = TelemetryMono.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 12.sp)

internal fun tonalContainer(accent: Color) = when (accent) {
    AccentManual -> AccentManualContainer
    AccentRecord -> AccentRecordContainer
    else -> AccentPrimaryContainer
}
