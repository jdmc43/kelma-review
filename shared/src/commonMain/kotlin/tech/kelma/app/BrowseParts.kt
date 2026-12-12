package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The card browser's quick filters, shared by desktop's sidebar and the phone's chips. */
internal enum class BrowseFilter(
    val label: String,
    val shortLabel: String,
    val term: String,
    val state: BrowseCardState?,
) {
    All("All cards", "All", "", null),
    New("New", "New", "is:new", BrowseCardState.New),
    Learning("Learning", "Learning", "is:learning", BrowseCardState.Learning),
    Review("Review", "Review", "is:review", BrowseCardState.Review),
    Suspended("Suspended", "Suspended", "is:suspended", BrowseCardState.Suspended),
    Waiting("Waiting for prerequisites", "Waiting", "is:waiting", null),
    ThisDevice("Added on this device", "On this device", "is:local", null),
    ;

    fun isActive(query: String): Boolean = if (term.isEmpty()) query.isBlank() else queryHasTerm(query, term)
}

/** Turns [filter] on or off; All clears the search. */
internal fun BrowseActions.onApplyFilter(filter: BrowseFilter) {
    if (filter == BrowseFilter.All) onQueryChange(TextFieldValue()) else onApplyTerm(filter.term)
}

/** The label for the added-on filter: its day when it is set ("Added Dec 11"), else what it does. */
internal fun browseAddedFilterLabel(query: String, nowMillis: Long): String =
    selectedBrowseCreationDate(query)?.let { "Added ${browseFilterDayLabel(it, nowMillis)}" } ?: "Added on a date…"

/** The colour that stands for a card's state, as the deck list shows new, learning and due cards. */
internal fun browseStateColor(state: BrowseCardState, desktop: Boolean): Color = when (state) {
    BrowseCardState.New -> if (desktop) KelmaDesktopColors.New else KelmaColors.NewCard
    BrowseCardState.Learning -> if (desktop) KelmaDesktopColors.Learn else KelmaColors.Bad
    BrowseCardState.Review -> if (desktop) KelmaDesktopColors.Due else KelmaColors.Good
    BrowseCardState.Suspended -> if (desktop) KelmaDesktopColors.TextMuted else KelmaColors.TextMuted
}

/** A small dot in a card state's colour; suspended cards get a ring, as they are set aside. */
@Composable
internal fun BrowseStateDot(state: BrowseCardState, desktop: Boolean, size: Dp = 7.dp) {
    val color = browseStateColor(state, desktop)
    val dot = Modifier.size(size)
    val suspended = state == BrowseCardState.Suspended
    Box(if (suspended) dot.border(1.5.dp, color, CircleShape) else dot.background(color, CircleShape))
}

/** The palette a browser part draws with, so desktop and phones share layouts but keep their own colours. */
internal class BrowseColors(
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val border: Color,
) {
    companion object {
        val Desktop: BrowseColors
            @Composable get() = BrowseColors(
                KelmaDesktopColors.TextPrimary,
                KelmaDesktopColors.TextSecondary,
                KelmaDesktopColors.TextMuted,
                KelmaDesktopColors.Border,
            )
        val Phone: BrowseColors
            @Composable get() = BrowseColors(
                KelmaColors.TextPrimary,
                KelmaColors.TextSecondary,
                KelmaColors.TextMuted,
                KelmaColors.SurfaceBorder,
            )
    }
}

/**
 * What the browser shows instead of rows: a pause while a slow first page loads, an empty collection with a way to
 * add cards, or a search with no match and a way out of it.
 */
@Composable
internal fun BrowseEmptyState(state: BrowseUiState, actions: BrowseActions, colors: BrowseColors) {
    // A quick first page shows nothing at all (a "Loading cards…" flashed on every opening).
    val slowLoading = rememberLingeringBusy(state.loading)
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        when {
            slowLoading -> Text("Loading cards…", color = colors.textMuted, fontSize = 14.sp)
            state.loading -> Unit
            state.totalCount == 0 && state.query.text.isBlank() -> EmptyMessage(
                icon = Icons.Rounded.Style,
                title = "No cards yet",
                body = "Cards you add, import or sync appear here, ready to search and edit.",
                action = "Add cards",
                onAction = actions.onAdd,
                colors = colors,
            )
            else -> EmptyMessage(
                icon = Icons.Rounded.SearchOff,
                title = "No cards match",
                body = "Nothing matches “${state.query.text.trim()}”. Try other words.",
                action = "Clear search",
                onAction = { actions.onQueryChange(TextFieldValue()) },
                colors = colors,
            )
        }
    }
}

@Composable
private fun EmptyMessage(
    icon: ImageVector,
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
    colors: BrowseColors,
) {
    Column(
        modifier = Modifier.widthIn(max = 340.dp).testTag("browse-empty"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(36.dp))
        Text(title, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(body, color = colors.textMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        Surface(
            modifier = Modifier
                .padding(top = 8.dp)
                .height(36.dp)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClick = onAction),
            color = Color.Transparent,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, colors.border),
        ) {
            Box(Modifier.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                Text(action, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
