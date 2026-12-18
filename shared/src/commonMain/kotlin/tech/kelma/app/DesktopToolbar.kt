package tech.kelma.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val LocalOpenStats = staticCompositionLocalOf<() -> Unit> { {} }

/** Opens Words (null: no Words tab, e.g. in a screenshot test). */
internal val LocalOpenWords = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
fun DesktopTopToolbar(
    onDecks: () -> Unit,
    onSync: () -> Unit,
    onAdd: () -> Unit = {},
    onBrowse: () -> Unit = {},
    onOptions: () -> Unit = {},
    syncing: Boolean = false,
    activeItem: String? = null,
    /** The content meets the Kelma scheme's bar with no gap: the reviewer, whose card and panel reach up to it. */
    flush: Boolean = false,
) {
    val onStats = LocalOpenStats.current
    val onAssistant = LocalOpenAssistant.current
    val onWords = LocalOpenWords.current
    val reviewPanel = LocalReviewAssistantPanel.current
    val items = buildList {
        add(ToolbarEntry("Decks", onDecks))
        add(ToolbarEntry("Add", onAdd))
        add(ToolbarEntry("Browse", onBrowse))
        onWords?.let { add(ToolbarEntry("Lemmas", it)) }
        add(ToolbarEntry("Options", onOptions))
        add(ToolbarEntry("Stats", onStats))
        onAssistant?.let { open ->
            // In the reviewer, Assistant toggles its side panel and is lit while it is open (the footer has no
            // second Assistant button); the guided review points here.
            add(
                reviewPanel?.let { panel ->
                    ToolbarEntry(
                        "Assistant",
                        panel::toggle,
                        on = panel.open,
                        tooltip = "Assistant ($ReviewAssistantShortcutLabel)",
                        modifier = Modifier.testTag("review-assistant-button").coachTarget(TourStep.Assistant),
                    )
                } ?: ToolbarEntry("Assistant", open),
            )
        }
        add(ToolbarEntry("Sync", onSync, loading = syncing))
    }
    if (kelmaLook) {
        KelmaDesktopTopBar(items, activeItem, gap = !flush)
        return
    }
    Box(
        modifier = Modifier.fillMaxWidth().height(82.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.width((if (onAssistant != null) 610.dp else 510.dp) + (if (onWords != null) 82.dp else 0.dp)).height(44.dp),
            color = KelmaDesktopColors.Toolbar,
            shape = kelmaRounded(24.dp),
            border = BorderStroke(1.dp, KelmaDesktopColors.Border),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { entry ->
                    ToolbarTooltip(entry.tooltip) {
                        DesktopToolbarItem(
                            entry.label,
                            entry.onClick,
                            loading = entry.loading,
                            selected = activeItem == entry.label || entry.on,
                            modifier = entry.modifier,
                        )
                    }
                }
            }
        }
    }
}

internal data class ToolbarEntry(
    val label: String,
    val onClick: () -> Unit,
    val loading: Boolean = false,
    /** A toggle that is on (the reviewer's assistant panel): lit as the current item is. */
    val on: Boolean = false,
    val tooltip: String? = null,
    val modifier: Modifier = Modifier,
)

/** The item's [tooltip] on hover, if it has one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToolbarTooltip(tooltip: String?, content: @Composable () -> Unit) {
    if (tooltip == null) return content()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) { content() }
}

@Composable
private fun DesktopToolbarItem(
    label: String,
    onClick: (() -> Unit)? = null,
    loading: Boolean = false,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val selectionState = selected
    val hovered by interactions.collectIsHoveredAsState()
    val background by animateColorAsState(
        when {
            selected -> KelmaDesktopColors.Gold.copy(alpha = 0.14f)
            // Visible in every theme (Classic's surfaces differ from the toolbar by a few shades).
            hovered -> KelmaDesktopColors.TextPrimary.copy(alpha = 0.10f)
            else -> androidx.compose.ui.graphics.Color.Transparent
        },
    )
    Box(
        modifier = modifier
            .height(36.dp)
            .width(if (label in setOf("Browse", "Options", "Assistant")) 96.dp else 74.dp)
            .background(background, kelmaRounded(18.dp))
            .semantics { this.selected = selectionState }
            .hoverable(interactions)
            .then(
                if (onClick == null) Modifier else Modifier
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(
                        interactionSource = interactions,
                        indication = null,
                        onClick = onClick,
                    ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.width(16.dp).height(16.dp),
                color = KelmaDesktopColors.Accent,
                strokeWidth = 2.dp,
            )
        } else {
            Text(
                text = label,
                color = if (selected || hovered) KelmaDesktopColors.Gold else KelmaDesktopColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
