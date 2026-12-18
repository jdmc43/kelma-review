package tech.kelma.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The Kelma scheme's window chrome, as the restyled sites' header: a charcoal bar across the window with a 1 px
 * dark rule and a faint highlight on top, its items plain text that light up on a soft square when hovered or
 * current. It replaces the floating pill toolbar of the other schemes.
 */

@Composable
internal fun KelmaDesktopTopBar(items: List<ToolbarEntry>, activeItem: String?, gap: Boolean = true) {
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(KelmaTopBarHeight)
                .background(Brush.verticalGradient(listOf(KelmaBevels.barTop, KelmaBevels.barBottom))),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxWidth().height(1.dp).align(Alignment.TopCenter).background(Color.White.copy(alpha = 0.10f)))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                items.forEach { entry ->
                    ToolbarTooltip(entry.tooltip) { KelmaTopBarItem(entry, selected = activeItem == entry.label || entry.on) }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(KelmaBevels.barBorder))
        if (gap) Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun KelmaTopBarItem(item: ToolbarEntry, selected: Boolean) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val lit = selected || hovered
    Box(
        item.modifier
            .height(32.dp)
            .background(if (lit) KelmaBevels.barItemOn else Color.Transparent, RoundedCornerShape(4.dp))
            .semantics { this.selected = selected }
            .hoverable(interactions)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactions, indication = null, onClick = item.onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        // The label keeps its place while a sync runs; the spinner sits over it.
        Text(
            item.label,
            color = if (item.loading) Color.Transparent else if (lit) KelmaBevels.barTextOn else KelmaBevels.barText,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
        if (item.loading) {
            CircularProgressIndicator(Modifier.size(15.dp), color = KelmaBevels.barText, strokeWidth = 2.dp)
        }
    }
}

/** The bar's height with its rule, so screens that sit under it can leave the same room. */
internal val KelmaTopBarHeight = 44.dp

/** The Kelma scheme's paper bevel under a hand-built utility button; nothing in the other schemes. */
internal fun Modifier.kelmaSecondaryBevel(hovered: Boolean, pressed: Boolean = false): Modifier =
    if (kelmaLook) bevel(KelmaBevels.secondary(hovered), KelmaButtonShape, pressed = pressed) else this

/** A hand-built button's fill: none in the Kelma scheme (its bevel shows), else [color]. */
internal fun kelmaFill(color: Color): Color = if (kelmaLook) Color.Transparent else color

/** The Kelma scheme's panel: card paper with a border, 8 dp corners and a 2 dp lip; nothing in the others. */
internal fun Modifier.kelmaPanel(): Modifier =
    if (kelmaLook) bevel(KelmaBevels.card(), RoundedCornerShape(8.dp), lip = 2.dp) else this

/** A phone bar's icons: ink in the Kelma scheme (green is for the one action), green in the others. */
internal val KelmaColors.BarIcon: Color get() = if (kelmaLook) TextSecondary else GoldSoft
