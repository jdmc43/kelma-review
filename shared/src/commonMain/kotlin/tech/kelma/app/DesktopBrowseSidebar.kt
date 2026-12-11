package tech.kelma.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Quick filters, then the decks as a tree, then the tags; each adds its term to the search or takes it away. */
@Composable
internal fun DesktopBrowseSidebar(state: BrowseUiState, actions: BrowseActions) {
    var creationDateDialogOpen by remember { mutableStateOf(false) }
    val query = state.query.text
    Column(
        modifier = Modifier
            .width(220.dp)
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        SidebarSection("Cards")
        BrowseFilter.entries.forEach { filter ->
            SidebarItem(filter.label, active = filter.isActive(query), leading = { FilterMark(filter) }) {
                actions.onApplyFilter(filter)
            }
        }
        SidebarItem(
            browseAddedFilterLabel(query, state.nowMillis),
            active = selectedBrowseCreationDate(query) != null,
            leading = { SidebarIcon(Icons.Rounded.CalendarToday) },
        ) { creationDateDialogOpen = true }
        if (state.decks.isNotEmpty()) SidebarSection("Decks")
        state.decks.forEach { (deck, count) ->
            val term = browseQualifier("deck", deck)
            SidebarItem(
                deckLeafName(deck),
                active = queryHasTerm(query, term),
                count = count,
                indent = deckDepth(deck),
            ) { actions.onApplyTerm(term) }
        }
        if (state.tags.isNotEmpty()) SidebarSection("Tags")
        state.tags.forEach { (tag, count) ->
            val term = browseQualifier("tag", tag)
            SidebarItem("#$tag", active = queryHasTerm(query, term), count = count) { actions.onApplyTerm(term) }
        }
    }
    if (creationDateDialogOpen) {
        CreationDateFilterDialog(
            initialDate = selectedBrowseCreationDate(query) ?: formatDueDate(state.nowMillis),
            onDismiss = { creationDateDialogOpen = false },
            onConfirm = { date ->
                creationDateDialogOpen = false
                val updated = setQueryTerm(query, "created:$date")
                actions.onQueryChange(TextFieldValue(updated, TextRange(updated.length)))
            },
        )
    }
}

@Composable
private fun SidebarSection(title: String) {
    Text(
        title,
        modifier = Modifier.padding(start = 10.dp, top = 16.dp, bottom = 6.dp),
        color = KelmaDesktopColors.TextMuted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun FilterMark(filter: BrowseFilter) {
    when {
        filter.state != null -> BrowseStateDot(filter.state, desktop = true, size = 8.dp)
        filter == BrowseFilter.Waiting -> SidebarIcon(Icons.Rounded.HourglassEmpty)
        filter == BrowseFilter.ThisDevice -> SidebarIcon(Icons.Rounded.Devices)
        else -> SidebarIcon(Icons.Rounded.Layers)
    }
}

@Composable
private fun SidebarIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = KelmaDesktopColors.TextMuted, modifier = Modifier.size(15.dp))
}

@Composable
private fun SidebarItem(
    label: String,
    active: Boolean,
    count: Int? = null,
    indent: Int = 0,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .pointerHoverIcon(PointerIcon.Hand)
            .hoverable(interactions)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick),
        color = when {
            active -> KelmaDesktopColors.Gold.copy(alpha = 0.13f)
            hovered -> KelmaDesktopColors.SurfaceHigh.copy(alpha = 0.7f)
            else -> Color.Transparent
        },
        shape = RoundedCornerShape(8.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp + 14.dp * indent, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.let {
                Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterStart) { it() }
            }
            Text(
                label,
                modifier = Modifier.weight(1f),
                color = if (active) KelmaDesktopColors.TextPrimary else KelmaDesktopColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            count?.let { Text("$it", color = KelmaDesktopColors.TextMuted, fontSize = 12.sp) }
        }
    }
}
