package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun MobileBrowseScreen(state: BrowseUiState, actions: BrowseActions, syncing: Boolean = false) {
    var confirmDelete by remember { mutableStateOf<BrowseCardRow?>(null) }
    var prerequisitesCardId by remember { mutableStateOf<Long?>(null) }
    var formattingNotetypeId by remember { mutableStateOf<Long?>(null) }
    var editingId by remember { mutableStateOf<Long?>(null) }
    val deckOptions = remember(state.decks) {
        state.decks.map { (name, count) -> DeckPickerOption(name, deckHierarchyNames(name).lastIndex, count) }
    }
    LaunchedEffect(state.selected?.cardId) { editingId = null }

    Surface(modifier = Modifier.fillMaxSize(), color = KelmaColors.Background) {
        Column(modifier = Modifier.statusBarsPadding()) {
            val selected = state.selected
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.fillMaxSize()) {
                    if (selected == null) {
                        MobileTopBar("Browse") {
                            MobileSyncButton(syncing = syncing, onSync = actions.onSync)
                        }
                        MobileDeckFilterPicker(
                            options = deckOptions,
                            selectedName = selectedBrowseDeck(state.query.text),
                            testTagPrefix = "mobile-browse",
                            onSelectName = actions.onSelectDeck,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        MobileBrowseSearch(state, actions)
                        KelmaTip(Tip.BrowseSearch, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
                        MobileBrowseChips(state, actions)
                        MobileBrowseList(state, actions)
                    } else {
                        MobileBrowseDetail(
                            row = selected,
                            state = state,
                            actions = actions,
                            editing = editingId == selected.cardId,
                            onStartEdit = { editingId = selected.cardId },
                            onStopEdit = { editingId = null },
                            onDelete = { confirmDelete = selected },
                            onPrerequisites = { prerequisitesCardId = selected.cardId },
                            onFormatting = { formattingNotetypeId = it },
                        )
                    }
                }
            }
            if (selected == null) {
                MobileBottomNavigation(
                    selected = MobileCollectionTab.Browse,
                    onDecks = actions.onDecks,
                    onBrowse = {},
                    onAdd = actions.onAdd,
                    onOptions = actions.onOptions,
                    onSyncLog = actions.onOpenSync,
                )
            }
        }
    }

    prerequisitesCardId?.let { CardPrerequisitesDialog(it) { prerequisitesCardId = null } }
    formattingNotetypeId?.let { FormattingRulesDialog(it) { formattingNotetypeId = null } }
    confirmDelete?.let { row ->
        DeleteNoteDialog(
            row = row,
            surface = KelmaColors.SurfaceElevated,
            textPrimary = KelmaColors.TextPrimary,
            textSecondary = KelmaColors.TextSecondary,
            accent = KelmaColors.Gold,
            onConfirm = { actions.onDelete(row); confirmDelete = null },
            onDismiss = { confirmDelete = null },
        )
    }
}

@Composable
private fun MobileBrowseSearch(state: BrowseUiState, actions: BrowseActions) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(48.dp),
        color = KelmaColors.Surface,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, if (focused) KelmaColors.TextMuted else KelmaColors.SurfaceBorder),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = KelmaColors.TextMuted, modifier = Modifier.size(20.dp))
            Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                if (state.query.text.isEmpty()) {
                    Text("Search cards", color = KelmaColors.TextMuted, fontSize = 16.sp, maxLines = 1)
                }
                BasicTextField(
                    value = state.query,
                    onValueChange = actions.onQueryChange,
                    modifier = Modifier.fillMaxWidth().testTag("browse-search"),
                    singleLine = true,
                    textStyle = TextStyle(color = KelmaColors.TextPrimary, fontSize = 16.sp),
                    cursorBrush = SolidColor(KelmaColors.GoldSoft),
                    interactionSource = interactions,
                )
            }
            if (state.query.text.isNotEmpty()) {
                IconButton(onClick = { actions.onQueryChange(TextFieldValue()) }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = KelmaColors.TextMuted)
                }
            }
        }
    }
}

@Composable
private fun MobileBrowseChips(state: BrowseUiState, actions: BrowseActions) {
    var creationDateDialogOpen by remember { mutableStateOf(false) }
    val query = state.query.text
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BrowseFilter.entries.forEach { filter ->
            FilterChip(filter.shortLabel, filter.isActive(query), filter.state) {
                actions.onApplyFilter(filter)
            }
        }
        FilterChip(browseAddedFilterLabel(query, state.nowMillis), selectedBrowseCreationDate(query) != null) {
            creationDateDialogOpen = true
        }
        state.tags.take(6).forEach { (tag, _) ->
            val term = browseQualifier("tag", tag)
            FilterChip("#$tag", queryHasTerm(query, term)) { actions.onApplyTerm(term) }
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
private fun FilterChip(label: String, active: Boolean, state: BrowseCardState? = null, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.height(34.dp).clickable(onClick = onClick),
        color = if (active) KelmaColors.Gold.copy(alpha = 0.16f) else KelmaColors.Surface,
        shape = RoundedCornerShape(17.dp),
        border = BorderStroke(1.dp, if (active) KelmaColors.GoldSoft else KelmaColors.SurfaceBorder),
    ) {
        Row(Modifier.padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            state?.let {
                BrowseStateDot(it, desktop = false)
                Box(Modifier.size(7.dp))
            }
            Text(
                label,
                color = if (active) KelmaColors.TextPrimary else KelmaColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MobileBrowseList(state: BrowseUiState, actions: BrowseActions) {
    val listState = rememberLazyListState()
    BrowsePagingEffect(listState, state.rows.size, state.hasMore, actions.onLoadMore)
    LaunchedEffect(state.query.text, state.sorting) { listState.scrollToItem(0) }
    Text(
        state.countLabel,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
        color = KelmaColors.TextMuted,
        fontSize = 12.sp,
    )
    if (state.rows.isEmpty()) {
        BrowseEmptyState(state, actions, BrowseColors.Phone)
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().platformPointerScroll(listState).testTag("browse-list"),
        state = listState,
    ) {
        items(state.rows, key = { it.cardId }) { row ->
            MobileBrowseRow(row, state.nowMillis) { actions.onSelect(row.cardId) }
        }
        if (state.loadingMore) {
            item {
                Text(
                    "Loading more…",
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    color = KelmaColors.TextMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** A card in the list: its state dot, question and answer, and when it comes back with its deck. */
@Composable
private fun MobileBrowseRow(row: BrowseCardRow, nowMillis: Long, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("browse-row-${row.cardId}")) {
        Row(
            modifier = Modifier.padding(start = 18.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.padding(top = 7.dp)) { BrowseStateDot(row.state, desktop = false, size = 8.dp) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    browsePreview(row.question).ifBlank { "—" },
                    color = KelmaColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    browsePreview(row.answer).ifBlank { "\u00A0" },
                    modifier = Modifier.padding(top = 2.dp),
                    color = KelmaColors.TextSecondary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(Modifier.padding(start = 12.dp).widthIn(max = 132.dp), horizontalAlignment = Alignment.End) {
                Text(
                    browseWhenLabel(row, nowMillis),
                    color = if (browseIsDue(row.dueMillis, nowMillis)) KelmaColors.Good else KelmaColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                Text(
                    deckLeafName(row.deck),
                    modifier = Modifier.padding(top = 3.dp),
                    color = KelmaColors.TextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(Modifier.padding(start = 38.dp), color = KelmaColors.Hairline)
    }
}
