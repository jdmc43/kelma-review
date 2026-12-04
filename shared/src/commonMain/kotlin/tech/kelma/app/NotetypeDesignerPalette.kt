package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Semantic colours of the Note types screen, from the desktop or mobile theme family. */
internal data class DesignerPalette(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val border: Color,
    val text: Color,
    val secondary: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val bad: Color,
    val desktop: Boolean,
) {
    /** Touch targets on phones, compact controls with the pointer. */
    val control get() = if (desktop) 32.dp else 44.dp

    /** The same colours for controls shared with other screens (formatting rules, typing). */
    fun semantic(): AssistantPalette =
        AssistantPalette(background, surface, surfaceHigh, border, text, secondary, muted, accent, onAccent, KelmaColors.Good, bad)
}

internal fun designerPalette(desktop: Boolean): DesignerPalette = if (desktop) {
    DesignerPalette(
        background = KelmaDesktopColors.Background,
        surface = KelmaDesktopColors.Surface,
        surfaceHigh = KelmaDesktopColors.SurfaceHigh,
        border = KelmaDesktopColors.Border,
        text = KelmaDesktopColors.TextPrimary,
        secondary = KelmaDesktopColors.TextSecondary,
        muted = KelmaDesktopColors.TextMuted,
        accent = KelmaDesktopColors.Gold,
        onAccent = KelmaDesktopColors.Background,
        bad = KelmaColors.Bad,
        desktop = true,
    )
} else {
    DesignerPalette(
        background = KelmaColors.Background,
        surface = KelmaColors.Surface,
        surfaceHigh = KelmaColors.SurfaceHigh,
        border = KelmaColors.SurfaceBorder,
        text = KelmaColors.TextPrimary,
        secondary = KelmaColors.TextSecondary,
        muted = KelmaColors.TextMuted,
        accent = KelmaColors.Gold,
        onAccent = KelmaColors.Background,
        bad = KelmaColors.Bad,
        desktop = false,
    )
}

/** A small toggle chip: a style button, a tab, a choice. [description] names it for screen readers. */
@Composable
internal fun DesignerChip(
    label: String,
    selected: Boolean,
    palette: DesignerPalette,
    modifier: Modifier = Modifier,
    description: String = label,
    bold: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier
            .sizeIn(minWidth = palette.control, minHeight = palette.control)
            .semantics {
                role = Role.Button
                this.selected = selected
                contentDescription = description
            }
            .clickable(enabled = enabled, onClick = onClick),
        color = if (selected) palette.surfaceHigh else palette.surface,
        shape = RoundedCornerShape(if (palette.desktop) 7.dp else 10.dp),
        border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
    ) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (!enabled) palette.muted else if (selected) palette.text else palette.secondary,
                fontSize = if (palette.desktop) 13.sp else 15.sp,
                fontWeight = if (bold || selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

/** A section heading in the screen's muted capitals. */
@Composable
internal fun DesignerHeading(text: String, palette: DesignerPalette, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier, color = palette.muted, fontSize = if (palette.desktop) 10.sp else 12.sp, fontWeight = FontWeight.Bold)
}
