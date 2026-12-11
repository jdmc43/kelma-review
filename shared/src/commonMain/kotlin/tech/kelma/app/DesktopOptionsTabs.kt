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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The parts of desktop Options, each its own page under the same tabs. */
internal enum class OptionsPage(val label: String, val testTag: String) {
    Decks("Deck options", "desktop-deck-options"),
    NoteTypes("Note types", "desktop-note-types"),
    Plugins("Plugins", "desktop-plugin-manager"),
}

/** Where each Options tab goes; a page that isn't offered (plugins off, Note types in Basic) has none. */
internal class OptionsPages(
    val onDecks: () -> Unit,
    val onNoteTypes: (() -> Unit)?,
    val onPlugins: (() -> Unit)?,
    val onCommands: (() -> Unit)?,
)

/**
 * The tabs under the toolbar on every Options page: centred, so they stay where they are whichever page is open
 * (the pages lay out differently below them), with the command palette's button at the right.
 */
@Composable
internal fun DesktopOptionsTabs(current: OptionsPage, pages: OptionsPages) {
    val border = KelmaDesktopColors.Border
    Box(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .padding(horizontal = 28.dp)
            .drawBehind {
                drawLine(border, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1f)
            },
    ) {
        Row(Modifier.align(Alignment.Center).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            OptionsTab(OptionsPage.Decks, current, pages.onDecks)
            pages.onNoteTypes?.let { OptionsTab(OptionsPage.NoteTypes, current, it) }
            pages.onPlugins?.let { OptionsTab(OptionsPage.Plugins, current, it) }
        }
        pages.onCommands?.let { open ->
            val modifier = Modifier.align(Alignment.CenterEnd).testTag("desktop-command-palette")
            QuietButton("Commands", "⌘K", modifier, open)
        }
    }
}

@Composable
private fun OptionsTab(page: OptionsPage, current: OptionsPage, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val active = page == current
    Column(
        Modifier
            .fillMaxHeight()
            .hoverable(interactions)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactions, indication = null) { if (!active) onClick() }
            .semantics {
                role = Role.Tab
                selected = active
            }
            .testTag(page.testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Text(
            page.label,
            color = when {
                active -> KelmaDesktopColors.TextPrimary
                hovered -> KelmaDesktopColors.TextSecondary
                else -> KelmaDesktopColors.TextMuted
            },
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        // The underline is always there (transparent when inactive), so the label never moves.
        Box(
            Modifier
                .width(28.dp)
                .height(2.dp)
                .background(if (active) KelmaDesktopColors.Gold else Color.Transparent, RoundedCornerShape(1.dp)),
        )
    }
}

@Composable
private fun QuietButton(label: String, shortcut: String, modifier: Modifier, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    Row(
        modifier
            .height(30.dp)
            .background(
                if (hovered) KelmaDesktopColors.SurfaceHigh else Color.Transparent,
                RoundedCornerShape(8.dp),
            )
            .hoverable(interactions)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = KelmaDesktopColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Text(shortcut, Modifier.padding(start = 8.dp), color = KelmaDesktopColors.TextMuted, fontSize = 12.sp)
    }
}
