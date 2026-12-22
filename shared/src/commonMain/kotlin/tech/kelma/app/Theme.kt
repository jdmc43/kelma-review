package tech.kelma.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// The colours of the scheme in use (KelmaColorSchemeState): reading them in a composable
// recomposes it when the scheme changes.
object KelmaColors {
    val Background: Color get() = mobilePalette().background
    val BackgroundAlt: Color get() = mobilePalette().backgroundAlt
    val Surface: Color get() = mobilePalette().surface
    val SurfaceElevated: Color get() = mobilePalette().surfaceElevated
    val SurfaceHigh: Color get() = mobilePalette().surfaceHigh
    val SurfaceBorder: Color get() = mobilePalette().surfaceBorder
    val Hairline: Color get() = mobilePalette().hairline
    val Gold: Color get() = mobilePalette().gold
    val GoldSoft: Color get() = mobilePalette().goldSoft
    val GoldBright: Color get() = mobilePalette().goldBright
    val TextPrimary: Color get() = mobilePalette().textPrimary
    val TextSecondary: Color get() = mobilePalette().textSecondary
    val TextMuted: Color get() = mobilePalette().textMuted
    val Good: Color get() = mobilePalette().good
    val Bad: Color get() = mobilePalette().bad
    val Hard: Color get() = mobilePalette().hard
}

object KelmaDesktopColors {
    val Background: Color get() = desktopPalette().background
    val Toolbar: Color get() = desktopPalette().toolbar
    val Surface: Color get() = desktopPalette().surface
    val SurfaceHigh: Color get() = desktopPalette().surfaceHigh
    val Border: Color get() = desktopPalette().border
    val TextPrimary: Color get() = desktopPalette().textPrimary
    val TextSecondary: Color get() = desktopPalette().textSecondary
    val TextMuted: Color get() = desktopPalette().textMuted
    val Accent: Color get() = desktopPalette().accent
    val Gold: Color get() = desktopPalette().gold
    val Due: Color get() = desktopPalette().due
    val UtilityButton: Color get() = desktopPalette().utilityButton
    val UtilityHover: Color get() = desktopPalette().utilityHover
}

// Material's light or dark defaults under Kelma's colours (light only for the Kelma scheme in a light system).
private fun baseColorScheme(): ColorScheme = if (KelmaColorSchemeState.light) lightColorScheme() else darkColorScheme()

private fun mobileColorScheme(): ColorScheme = baseColorScheme().copy(
    primary = KelmaColors.Gold,
    onPrimary = KelmaColors.Background,
    primaryContainer = KelmaColors.SurfaceElevated,
    onPrimaryContainer = KelmaColors.GoldSoft,
    secondary = KelmaColors.GoldSoft,
    onSecondary = KelmaColors.Background,
    secondaryContainer = KelmaColors.SurfaceHigh,
    onSecondaryContainer = KelmaColors.TextPrimary,
    tertiary = KelmaColors.Good,
    onTertiary = KelmaColors.Background,
    tertiaryContainer = KelmaColors.SurfaceElevated,
    onTertiaryContainer = KelmaColors.Good,
    background = KelmaColors.Background,
    onBackground = KelmaColors.TextPrimary,
    surface = KelmaColors.Background,
    onSurface = KelmaColors.TextPrimary,
    surfaceVariant = KelmaColors.Surface,
    // Menus, dialogs, switches: without these Material's own lavender shows.
    surfaceTint = KelmaColors.Surface,
    surfaceBright = KelmaColors.Surface,
    surfaceDim = KelmaColors.Background,
    surfaceContainerLowest = KelmaColors.Surface,
    surfaceContainerLow = KelmaColors.Surface,
    surfaceContainer = KelmaColors.SurfaceElevated,
    surfaceContainerHigh = KelmaColors.SurfaceElevated,
    surfaceContainerHighest = KelmaColors.SurfaceHigh,
    onSurfaceVariant = KelmaColors.TextSecondary,
    outline = KelmaColors.SurfaceBorder,
    outlineVariant = KelmaColors.Hairline,
    error = KelmaColors.Bad,
    onError = KelmaColors.Background,
    errorContainer = KelmaColors.SurfaceElevated,
    onErrorContainer = KelmaColors.Bad,
)

private fun desktopColorScheme(): ColorScheme = baseColorScheme().copy(
    primary = KelmaDesktopColors.Gold,
    onPrimary = KelmaDesktopColors.Background,
    primaryContainer = KelmaDesktopColors.SurfaceHigh,
    onPrimaryContainer = KelmaDesktopColors.TextPrimary,
    secondary = KelmaDesktopColors.TextSecondary,
    onSecondary = KelmaDesktopColors.Background,
    secondaryContainer = KelmaDesktopColors.SurfaceHigh,
    onSecondaryContainer = KelmaDesktopColors.TextPrimary,
    tertiary = KelmaDesktopColors.Accent,
    onTertiary = KelmaDesktopColors.Background,
    tertiaryContainer = KelmaDesktopColors.SurfaceHigh,
    onTertiaryContainer = KelmaDesktopColors.TextPrimary,
    background = KelmaDesktopColors.Background,
    onBackground = KelmaDesktopColors.TextPrimary,
    surface = KelmaDesktopColors.Background,
    onSurface = KelmaDesktopColors.TextPrimary,
    surfaceVariant = KelmaDesktopColors.Surface,
    // Menus, dialogs, switches: without these Material's own lavender shows.
    surfaceTint = KelmaDesktopColors.Surface,
    surfaceBright = KelmaDesktopColors.Surface,
    surfaceDim = KelmaDesktopColors.Background,
    surfaceContainerLowest = KelmaDesktopColors.Surface,
    surfaceContainerLow = KelmaDesktopColors.Surface,
    surfaceContainer = KelmaDesktopColors.Surface,
    surfaceContainerHigh = KelmaDesktopColors.Surface,
    surfaceContainerHighest = KelmaDesktopColors.SurfaceHigh,
    onSurfaceVariant = KelmaDesktopColors.TextSecondary,
    outline = KelmaDesktopColors.Border,
    outlineVariant = KelmaDesktopColors.Border,
    error = KelmaColors.Bad,
    onError = KelmaDesktopColors.Background,
    errorContainer = KelmaDesktopColors.SurfaceHigh,
    onErrorContainer = KelmaColors.Bad,
)

private val MobileShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
)

private val DesktopShapes = Shapes(
    small = RoundedCornerShape(5.dp),
    medium = RoundedCornerShape(7.dp),
    large = RoundedCornerShape(10.dp),
)

private val MobileTypography = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
).withProportionalLineHeights()
private val DesktopTypography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Normal),
    headlineMedium = TextStyle(fontSize = 25.sp, lineHeight = 33.sp, fontWeight = FontWeight.Normal),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
).withProportionalLineHeights()

/**
 * The same styles with each line height as a ratio of its font size (em) instead of a fixed sp value. Most text sets
 * its own size on top of the default body style; a fixed 22-24 sp line height then double-spaced every small caption
 * and squeezed every larger title. With a ratio, a style's own size keeps its line height and any other size gets the
 * same rhythm. Every style is converted, because Material blends two of them (a text field's label) and can't mix units.
 */
internal fun Typography.withProportionalLineHeights(): Typography = Typography(
    displayLarge = displayLarge.proportional(),
    displayMedium = displayMedium.proportional(),
    displaySmall = displaySmall.proportional(),
    headlineLarge = headlineLarge.proportional(),
    headlineMedium = headlineMedium.proportional(),
    headlineSmall = headlineSmall.proportional(),
    titleLarge = titleLarge.proportional(),
    titleMedium = titleMedium.proportional(),
    titleSmall = titleSmall.proportional(),
    bodyLarge = bodyLarge.proportional(),
    bodyMedium = bodyMedium.proportional(),
    bodySmall = bodySmall.proportional(),
    labelLarge = labelLarge.proportional(),
    labelMedium = labelMedium.proportional(),
    labelSmall = labelSmall.proportional(),
)

private fun TextStyle.proportional(): TextStyle =
    if (lineHeight.isSp && fontSize.isSp) copy(lineHeight = (lineHeight.value / fontSize.value).em) else this

@Composable
fun KelmaTheme(content: @Composable () -> Unit) {
    // The Kelma scheme is light or dark with the system; kept current before anything reads the colours.
    val systemDark = isSystemInDarkTheme()
    if (KelmaColorSchemeState.systemDark != systemDark) KelmaColorSchemeState.systemDark = systemDark
    MaterialTheme(
        colorScheme = remember(KelmaColorSchemeState.current, systemDark) {
            if (isDesktopApp) desktopColorScheme() else mobileColorScheme()
        },
        shapes = if (kelmaLook) KelmaShapes else if (isDesktopApp) DesktopShapes else MobileShapes,
        typography = if (isDesktopApp) DesktopTypography else MobileTypography,
        content = content,
    )
}
