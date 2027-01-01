package dev.iris.viewfinder

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val IrisScheme: ColorScheme = darkColorScheme(
    primary = AccentPrimary,
    onPrimary = BgCanvas,
    primaryContainer = AccentPrimaryContainer,
    onPrimaryContainer = AccentPrimary,
    secondary = AccentManual,
    onSecondary = BgCanvas,
    secondaryContainer = AccentManualContainer,
    onSecondaryContainer = AccentManual,
    tertiary = AccentPrimary,
    onTertiary = BgCanvas,
    tertiaryContainer = AccentPrimaryContainer,
    onTertiaryContainer = AccentPrimary,
    background = BgCanvas,
    onBackground = TextPrimary,
    surface = Surface1,
    onSurface = TextPrimary,
    surfaceVariant = Surface2,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = BgCanvas,
    surfaceContainerLow = Surface1,
    surfaceContainer = Surface1,
    surfaceContainerHigh = Surface2,
    surfaceContainerHighest = Surface3,
    outline = BorderStrong,
    outlineVariant = BorderSubtle,
    error = AccentRecord,
    onError = BgCanvas,
    errorContainer = AccentRecordContainer,
    onErrorContainer = AccentRecord,
)

internal val RecordRed = AccentRecord
internal val MeterGreen = AccentPrimary

internal val IrisTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 52.sp,
        lineHeight = 56.sp,
        fontFamily = FontFamily.SansSerif,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Light,
        letterSpacing = (-1).sp,
    ),
    titleLarge = SheetTitle,
    titleMedium = BodyRow,
    labelLarge = ChipLabel,
    labelMedium = ChipLabel,
    labelSmall = MicroBadge,
    bodyMedium = BodyRow,
    bodySmall = TelemetryMono,
)

@Composable
internal fun IrisTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = IrisScheme, typography = IrisTypography, content = content)
}
