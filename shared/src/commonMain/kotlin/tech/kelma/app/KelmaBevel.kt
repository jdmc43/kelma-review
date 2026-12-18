package tech.kelma.app

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The Kelma scheme looks like the restyled sites (kelma.tech, kelmareview.net, Kelma Immersion): quiet late-2000s
 * bevels. A control is a top-to-bottom gradient with a 1 px border, a 1 px lip under it and a faint highlight along
 * its top; corners are small (5 dp for buttons, 8 dp for panels) and the top bar is charcoal in light and dark. The
 * colours are the sites' (site.css, kelma-theme.css). Classic and Kelma olive keep their own shapes and flat fills.
 */

/** The restyle's look is in use: the Kelma scheme. */
internal val kelmaLook: Boolean get() = KelmaColorSchemeState.current == KelmaColorScheme.Kelma

/** A rounded corner: as given, or the restyle's smaller one in the Kelma scheme (no pills, no large blobs). */
internal fun kelmaRounded(radius: Dp): RoundedCornerShape = RoundedCornerShape(if (kelmaLook) kelmaRadius(radius) else radius)

internal fun kelmaRadius(radius: Dp): Dp = when {
    radius >= 100.dp -> 5.dp
    radius >= 16.dp -> 8.dp
    radius > 8.dp -> 6.dp
    else -> radius
}

/** The Kelma scheme's Material shapes: fields 4 dp, buttons 5, cards 6 to 8, dialogs 10. */
internal val KelmaShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(5.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(10.dp),
)

/** The restyle's buttons: 5 dp corners. */
internal val KelmaButtonShape = RoundedCornerShape(5.dp)

/** One bevel: its gradient, border, lip, top highlight and text. */
internal data class Bevel(
    val top: Color,
    val bottom: Color,
    val border: Color,
    val lip: Color,
    val highlight: Color,
    val text: Color,
)

internal object KelmaBevels {
    private val dark: Boolean get() = KelmaColorSchemeState.systemDark

    /** The one green action (Show answer, Study Now). */
    fun primary(hovered: Boolean = false): Bevel = if (dark) {
        Bevel(
            top = Color(if (hovered) 0xFF70D49D else 0xFF5EC48C),
            bottom = Color(if (hovered) 0xFF51B67F else 0xFF44A671),
            border = Color(0xFF34875A),
            lip = Color(0xFF276E47),
            highlight = Color.White.copy(alpha = 0.45f),
            text = Color(0xFF0E1E15),
        )
    } else {
        Bevel(
            top = Color(if (hovered) 0xFF2A9B62 else 0xFF248C58),
            bottom = Color(if (hovered) 0xFF1D794A else 0xFF186B41),
            border = Color(0xFF125231),
            lip = Color(0xFF104A2C),
            highlight = Color.White.copy(alpha = 0.28f),
            text = Color.White,
        )
    }

    /** Every other button: paper (or charcoal) with an ink label. */
    fun secondary(hovered: Boolean = false): Bevel = if (dark) {
        Bevel(
            top = Color(if (hovered) 0xFF2C3037 else 0xFF262A30),
            bottom = Color(0xFF1C1F24),
            border = Color(if (hovered) 0xFF8C9097 else 0xFF3A3F47),
            lip = Color(0xFF101216),
            highlight = Color.White.copy(alpha = 0.08f),
            text = Color(0xFFECEBE6),
        )
    } else {
        Bevel(
            top = Color(0xFFFFFDF8),
            bottom = Color(if (hovered) 0xFFE6DFCD else 0xFFEDE6D6),
            border = Color(if (hovered) 0xFF767065 else 0xFFC6BEAE),
            lip = Color(0xFFCDC5B4),
            highlight = Color.White.copy(alpha = 0.9f),
            text = Color(0xFF161513),
        )
    }

    /** A toggle that is on (the reviewer's Assistant while its panel is open): pressed in, shaded along its top. */
    fun sunken(): Bevel = if (dark) {
        Bevel(
            Color(0xFF15171B), Color(0xFF1E2126), Color(0xFF3A3F47), Color.Transparent,
            Color.Black.copy(alpha = 0.35f), Color(0xFFECEBE6),
        )
    } else {
        Bevel(
            Color(0xFFE2DBC9), Color(0xFFEDE7D8), Color(0xFFB8B0A0), Color.Transparent,
            Color.Black.copy(alpha = 0.08f), Color(0xFF161513),
        )
    }

    /** A panel (the deck list): card paper, a border and a 2 dp lip. */
    fun card(): Bevel = if (dark) {
        Bevel(
            Color(0xFF1C1F23), Color(0xFF16191D), Color(0xFF333842), Color(0xFF0F1115),
            Color.White.copy(alpha = 0.05f), Color(0xFFECEBE6),
        )
    } else {
        Bevel(
            Color(0xFFFFFDF8), Color(0xFFF7F2E4), Color(0xFFCCC4B4), Color(0xFFD5CDBC),
            Color.White.copy(alpha = 0.95f), Color(0xFF161513),
        )
    }

    /** The charcoal top bar, the same in light and dark (as the sites'). */
    val barTop: Color get() = Color(if (dark) 0xFF22252B else 0xFF262420)
    val barBottom: Color get() = Color(if (dark) 0xFF14161A else 0xFF161513)
    val barBorder: Color get() = Color(if (dark) 0xFF0B0C0E else 0xFF0E0D0B)
    val barText: Color = Color(0xFFD7D5CE)
    val barTextOn: Color = Color.White
    val barItemOn: Color = Color.White.copy(alpha = 0.10f)
}

/** Draws [bevel] in [shape] behind the content, with its [lip] under it (pressed: no lip and no highlight). */
internal fun Modifier.bevel(bevel: Bevel, shape: Shape, lip: Dp = 1.dp, pressed: Boolean = false): Modifier = drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    val lipPx = if (pressed) 0f else lip.toPx()
    if (lipPx > 0f) translate(top = lipPx) { drawOutline(outline, bevel.lip) }
    drawOutline(outline, Brush.verticalGradient(listOf(bevel.top, bevel.bottom)))
    val stroke = 1.dp.toPx()
    if (!pressed) {
        val inset = 6.dp.toPx().coerceAtMost(size.width / 4)
        drawLine(bevel.highlight, Offset(inset, stroke * 1.5f), Offset(size.width - inset, stroke * 1.5f), stroke)
    }
    drawOutline(outline, bevel.border, style = Stroke(stroke))
}
