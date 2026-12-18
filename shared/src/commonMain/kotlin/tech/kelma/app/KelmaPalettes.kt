package tech.kelma.app

import androidx.compose.ui.graphics.Color

/*
 * The Kelma scheme: the look of Kelma's websites and Kelma Immersion (warm paper and ink when light,
 * charcoal when dark, one Kelma green for actions). It is light or dark with the system, as those sites
 * are; their design tokens (kelma-theme.css) are the source of these colours.
 */

internal val KelmaLightMobilePalette = MobilePalette(
    background = Color(0xFFF5F0E4),
    backgroundAlt = Color(0xFFEAE3D2),
    surface = Color(0xFFFFFDF8),
    surfaceElevated = Color(0xFFFBF8F1),
    surfaceHigh = Color(0xFFEAE3D2),
    surfaceBorder = Color(0xFFCCC4B4),
    hairline = Color(0xFFD6CEC0),
    gold = Color(0xFF1D7A4C),
    goldSoft = Color(0xFF155C39),
    goldBright = Color(0xFF248C58),
    textPrimary = Color(0xFF161513),
    textSecondary = Color(0xFF504C45),
    textMuted = Color(0xFF767065),
    good = Color(0xFF1D7A4C),
    bad = Color(0xFFB84A39),
    hard = Color(0xFFA16207),
)

internal val KelmaDarkMobilePalette = MobilePalette(
    background = Color(0xFF131518),
    backgroundAlt = Color(0xFF191C20),
    surface = Color(0xFF1C1F23),
    surfaceElevated = Color(0xFF22262B),
    surfaceHigh = Color(0xFF2A2F36),
    surfaceBorder = Color(0xFF333842),
    hairline = Color(0xFF2C3037),
    gold = Color(0xFF5EC48C),
    goldSoft = Color(0xFF92E2B6),
    goldBright = Color(0xFFA8EBC6),
    textPrimary = Color(0xFFECEBE6),
    textSecondary = Color(0xFFB8BBC0),
    textMuted = Color(0xFF8C9097),
    good = Color(0xFF6FD39B),
    bad = Color(0xFFF08372),
    hard = Color(0xFFE0B15A),
)

internal val KelmaLightDesktopPalette = DesktopPalette(
    background = Color(0xFFF5F0E4),
    toolbar = Color(0xFFFFFDF8),
    surface = Color(0xFFFFFDF8),
    surfaceHigh = Color(0xFFEAE3D2),
    border = Color(0xFFCCC4B4),
    textPrimary = Color(0xFF161513),
    textSecondary = Color(0xFF504C45),
    textMuted = Color(0xFF767065),
    accent = Color(0xFF1D7A4C),
    gold = Color(0xFF1D7A4C),
    due = Color(0xFF1D7A4C),
    utilityButton = Color(0xFFFFFDF8),
    utilityHover = Color(0xFFEAE3D2),
)

internal val KelmaDarkDesktopPalette = DesktopPalette(
    background = Color(0xFF131518),
    toolbar = Color(0xFF1C1F23),
    surface = Color(0xFF1C1F23),
    surfaceHigh = Color(0xFF262A30),
    border = Color(0xFF333842),
    textPrimary = Color(0xFFECEBE6),
    textSecondary = Color(0xFFB8BBC0),
    textMuted = Color(0xFF8C9097),
    accent = Color(0xFF6FD39B),
    gold = Color(0xFF5EC48C),
    due = Color(0xFF6FD39B),
    utilityButton = Color(0xFF2A2F36),
    utilityHover = Color(0xFF3A3F47),
)
