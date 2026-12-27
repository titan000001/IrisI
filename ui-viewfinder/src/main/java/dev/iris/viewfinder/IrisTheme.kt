package dev.iris.viewfinder

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * IrisI "Optical Bench" design system.
 * Inspired by machined rangefinders and darkroom instruments:
 * void-black optical stage, anodized graphite decks, unbleached bone ink,
 * brass-tungsten index amber, signal vermilion record mark, and razor hairlines.
 */
internal object Bench {
    val Void = Color(0xFF000000)
    val Deck = Color(0xFF080809)
    val Raised = Color(0xFF111214)
    val Recessed = Color(0xFF050506)
    val Hairline = Color(0xFF202226)
    val HairlineStrong = Color(0xFF363940)

    val Bone = Color(0xFFEAE6DC)
    val InkMuted = Color(0xFF7B7D84)
    val InkDim = Color(0xFF47494F)

    val Brass = Color(0xFFE2A84B)       // Signature engraved index mark
    val BrassSoft = Color(0xFF2A2112)   // Subtle recessed warm wash
    val Vermilion = Color(0xFFE8412C)   // Live record / destructive alert
    val SignalGreen = Color(0xFF56C98D) // Safe audio meter level
}

private val BenchScheme: ColorScheme = darkColorScheme(
    primary = Bench.Brass,
    onPrimary = Bench.Void,
    primaryContainer = Bench.BrassSoft,
    onPrimaryContainer = Bench.Brass,
    secondary = Bench.Bone,
    onSecondary = Bench.Void,
    secondaryContainer = Bench.Raised,
    onSecondaryContainer = Bench.Bone,
    tertiary = Bench.SignalGreen,
    onTertiary = Bench.Void,
    background = Bench.Void,
    onBackground = Bench.Bone,
    surface = Bench.Deck,
    onSurface = Bench.Bone,
    surfaceVariant = Bench.Raised,
    onSurfaceVariant = Bench.InkMuted,
    surfaceContainerLowest = Bench.Void,
    surfaceContainerLow = Bench.Deck,
    surfaceContainer = Bench.Deck,
    surfaceContainerHigh = Bench.Raised,
    surfaceContainerHighest = Bench.Hairline,
    outline = Bench.HairlineStrong,
    outlineVariant = Bench.Hairline,
    error = Bench.Vermilion,
    onError = Bench.Void,
    errorContainer = Color(0xFF2C110E),
    onErrorContainer = Bench.Vermilion,
)

internal val RecordRed = Bench.Vermilion
internal val MeterGreen = Bench.SignalGreen

internal data class IrisColors(
    val scheme: ColorScheme,
    val record: Color = Bench.Vermilion,
    val meterGood: Color = Bench.SignalGreen,
)

internal val LocalIrisColors = staticCompositionLocalOf { IrisColors(BenchScheme) }

internal val IrisTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 52.sp,
        lineHeight = 56.sp,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Normal,
        letterSpacing = (-1).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 20.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 2.0.sp,
    ),
    titleMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 11.5.sp,
        lineHeight = 14.sp,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 10.5.sp,
        lineHeight = 13.sp,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.0.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 9.5.sp,
        lineHeight = 12.sp,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.4.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        letterSpacing = 0.3.sp,
    ),
)

@Composable
internal fun IrisTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIrisColors provides IrisColors(BenchScheme)) {
        MaterialTheme(
            colorScheme = BenchScheme,
            typography = IrisTypography,
            content = content,
        )
    }
}
