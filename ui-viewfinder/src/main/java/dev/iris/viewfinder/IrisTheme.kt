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
 * IrisI "Tactile Material You" design system.
 * Physical-tactile hardware realism infused with Material 3 organic superellipses
 * and luminous glow states on a true-black optical stage.
 */
internal object IrisPalette {
    val Void = Color(0xFF000000)         // True-black optical viewfinder stage (OLED)
    val Surface = Color(0xFF0F1115)      // Primary dark charcoal slate
    val Deck = Color(0xFF12151C)         // Control deck base
    val Raised = Color(0xFF161920)       // Raised HUD containers & squircle chips
    val RaisedActive = Color(0xFF1D222C) // Active/pressed subtle surface lift
    val Recessed = Color(0xFF0A0C10)     // Recessed dial tracks & meters
    val GlassFill = Color(0xCC161920)    // Translucent dark-glass floating HUD
    val Border = Color(0xFF242A36)       // Fine embossed contour
    val BorderStrong = Color(0xFF343C4D) // Emphasized embossed rim
    val HighlightRim = Color(0x1FFFFFFF) // Top-edge physical bevel sheen

    val Ink = Color(0xFFF1F4F9)          // Crisp luminous primary text
    val InkSecondary = Color(0xFFAEB7C8) // Secondary metadata
    val InkMuted = Color(0xFF7D889E)     // Muted labels
    val Muted = Color(0xFF525D73)        // Inactive muted icons/tracks
    val InkDim = Color(0xFF3E4657)       // Disabled state

    val Cyan = Color(0xFF30E3CA)         // Primary active / luminous cyan glow
    val CyanSoft = Color(0x2830E3CA)     // Soft cyan container wash
    val Amber = Color(0xFFFFB800)        // Focus / EV / ISO warm amber gold
    val AmberSoft = Color(0x28FFB800)    // Soft amber container wash
    val Violet = Color(0xFFB388FF)       // Secondary accent (LUT / framing / creative)
    val VioletSoft = Color(0x26B388FF)   // Soft violet container wash
    val Coral = Color(0xFFFF4081)        // Alert / record / destructive accent
    val CoralSoft = Color(0x29FF4081)    // Soft coral container wash
    val SignalGreen = Color(0xFF4CE0A0)  // Safe audio meter level
    val PureWhite = Color(0xFFFFFFFF)    // Standard photo shutter core
}

/**
 * Compatibility alias so untouched call sites keep compiling cleanly while
 * migrating to the Tactile Material You palette.
 */
internal object Bench {
    val Void = IrisPalette.Void
    val Deck = IrisPalette.Surface
    val Raised = IrisPalette.Raised
    val Recessed = IrisPalette.Recessed
    val Hairline = IrisPalette.Border
    val HairlineStrong = IrisPalette.BorderStrong

    val Bone = IrisPalette.Ink
    val InkMuted = IrisPalette.InkMuted
    val InkDim = IrisPalette.InkDim

    val Brass = IrisPalette.Amber
    val BrassSoft = IrisPalette.AmberSoft
    val Vermilion = IrisPalette.Coral
    val SignalGreen = IrisPalette.SignalGreen
}

private val LuminousScheme: ColorScheme = darkColorScheme(
    primary = IrisPalette.Cyan,
    onPrimary = IrisPalette.Void,
    primaryContainer = IrisPalette.CyanSoft,
    onPrimaryContainer = IrisPalette.Cyan,
    secondary = IrisPalette.Amber,
    onSecondary = IrisPalette.Void,
    secondaryContainer = IrisPalette.AmberSoft,
    onSecondaryContainer = IrisPalette.Amber,
    tertiary = IrisPalette.Violet,
    onTertiary = IrisPalette.Void,
    tertiaryContainer = IrisPalette.VioletSoft,
    onTertiaryContainer = IrisPalette.Violet,
    background = IrisPalette.Void,
    onBackground = IrisPalette.Ink,
    surface = IrisPalette.Surface,
    onSurface = IrisPalette.Ink,
    surfaceVariant = IrisPalette.Raised,
    onSurfaceVariant = IrisPalette.InkMuted,
    surfaceContainerLowest = IrisPalette.Void,
    surfaceContainerLow = IrisPalette.Surface,
    surfaceContainer = IrisPalette.Deck,
    surfaceContainerHigh = IrisPalette.Raised,
    surfaceContainerHighest = IrisPalette.RaisedActive,
    outline = IrisPalette.BorderStrong,
    outlineVariant = IrisPalette.Border,
    error = IrisPalette.Coral,
    onError = IrisPalette.Void,
    errorContainer = IrisPalette.CoralSoft,
    onErrorContainer = IrisPalette.Coral,
)

internal val RecordRed = IrisPalette.Coral
internal val MeterGreen = IrisPalette.SignalGreen

internal data class IrisColors(
    val scheme: ColorScheme,
    val cyan: Color = IrisPalette.Cyan,
    val amber: Color = IrisPalette.Amber,
    val violet: Color = IrisPalette.Violet,
    val record: Color = IrisPalette.Coral,
    val meterGood: Color = IrisPalette.SignalGreen,
)

internal val LocalIrisColors = staticCompositionLocalOf { IrisColors(LuminousScheme) }

internal val IrisTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 52.sp,
        lineHeight = 56.sp,
        fontFamily = FontFamily.SansSerif,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Light,
        letterSpacing = (-1).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
    ),
    titleMedium = TextStyle(
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.1.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 12.sp,
        lineHeight = 15.sp,
        fontFamily = FontFamily.SansSerif,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 10.5.sp,
        lineHeight = 13.sp,
        fontFamily = FontFamily.SansSerif,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.7.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 9.5.sp,
        lineHeight = 12.sp,
        fontFamily = FontFamily.SansSerif,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.9.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        letterSpacing = 0.2.sp,
    ),
)

@Composable
internal fun IrisTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIrisColors provides IrisColors(LuminousScheme)) {
        MaterialTheme(
            colorScheme = LuminousScheme,
            typography = IrisTypography,
            content = content,
        )
    }
}
