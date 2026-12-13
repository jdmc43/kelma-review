package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The browser's columns, most important first. A narrow table drops columns (in [DropOrder]) instead of squeezing
 * them until their words wrap; fixed columns keep their width, the others share what is left.
 */
internal enum class BrowseColumn(val title: String, val sort: BrowseSort, val minWidth: Dp, val weight: Float?) {
    Question("Question", BrowseSort.Question, 170.dp, 3f),
    Answer("Answer", BrowseSort.Answer, 140.dp, 2.4f),
    Deck("Deck", BrowseSort.Deck, 120.dp, 1.3f),
    State("Stage", BrowseSort.State, 108.dp, null),
    Due("Due", BrowseSort.Due, 124.dp, null),
    Added("Added", BrowseSort.Created, 96.dp, null),
    Tags("Tags", BrowseSort.Tags, 110.dp, 1.1f),
}

private val DropOrder =
    listOf(BrowseColumn.Tags, BrowseColumn.Added, BrowseColumn.Deck, BrowseColumn.State, BrowseColumn.Answer)
private val TableInset = 20.dp

/** The columns that fit [width]; Tags only when the collection has tags. */
internal fun browseColumns(width: Dp, withTags: Boolean): List<BrowseColumn> {
    val columns = BrowseColumn.entries.filterTo(mutableListOf()) { withTags || it != BrowseColumn.Tags }
    for (column in DropOrder) {
        if (columns.fold(TableInset * 2) { total, it -> total + it.minWidth } <= width) break
        columns -= column
    }
    return columns
}

/** The search, the column titles and the rows (or what stands in for them). */
@Composable
internal fun DesktopBrowseResults(
    state: BrowseUiState,
    actions: BrowseActions,
    listState: LazyListState,
    searchFocus: FocusRequester,
    modifier: Modifier,
) {
    Column(modifier.fillMaxHeight()) {
        DesktopBrowseSearch(state, actions, searchFocus)
        KelmaTip(Tip.BrowseSearch, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = browseColumns(maxWidth, withTags = state.tags.isNotEmpty())
            Column(Modifier.fillMaxSize()) {
                if (state.rows.isEmpty()) {
                    BrowseEmptyState(state, actions, BrowseColors.Desktop)
                } else {
                    DesktopBrowseHeader(columns, state.sorting, actions)
                    LazyColumn(Modifier.fillMaxSize().testTag("browse-list"), state = listState) {
                        items(state.rows, key = { it.cardId }) { row ->
                            val selected = row.cardId in state.selection
                            DesktopBrowseRow(row, columns, state.nowMillis, selected) { modifiers ->
                                when {
                                    modifiers.isShiftPressed -> actions.onSelectMore(row.cardId, true)
                                    modifiers.isMetaPressed || modifiers.isCtrlPressed ->
                                        actions.onSelectMore(row.cardId, false)
                                    else -> actions.onSelect(row.cardId)
                                }
                            }
                        }
                        if (state.loadingMore) {
                            item {
                                Text(
                                    "Loading more…",
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                    color = KelmaDesktopColors.TextMuted,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopBrowseSearch(state: BrowseUiState, actions: BrowseActions, focus: FocusRequester) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = TableInset, end = TableInset, top = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.weight(1f).height(40.dp),
            color = KelmaDesktopColors.Surface,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, if (focused) KelmaDesktopColors.TextMuted else KelmaDesktopColors.Border),
        ) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = KelmaDesktopColors.TextMuted, modifier = Modifier.size(18.dp))
                Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (state.query.text.isEmpty()) {
                        Text("Search cards", color = KelmaDesktopColors.TextMuted, fontSize = 14.sp, maxLines = 1)
                    }
                    BasicTextField(
                        value = state.query,
                        onValueChange = actions.onQueryChange,
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("browse-search"),
                        singleLine = true,
                        textStyle = TextStyle(color = KelmaDesktopColors.TextPrimary, fontSize = 14.sp),
                        cursorBrush = SolidColor(KelmaDesktopColors.TextPrimary),
                        interactionSource = interactions,
                    )
                }
                if (state.query.text.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = KelmaDesktopColors.TextMuted,
                        modifier = Modifier
                            .size(18.dp)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { actions.onQueryChange(TextFieldValue()) },
                    )
                }
            }
        }
        // A fixed width, so the field doesn't move as the count changes.
        Text(
            state.countLabel,
            modifier = Modifier.width(96.dp).padding(start = 12.dp),
            color = KelmaDesktopColors.TextMuted,
            fontSize = 12.sp,
            textAlign = TextAlign.End,
            maxLines = 1,
        )
    }
}

private fun RowScope.cell(column: BrowseColumn): Modifier =
    column.weight?.let { Modifier.weight(it) } ?: Modifier.width(column.minWidth)

@Composable
private fun DesktopBrowseHeader(columns: List<BrowseColumn>, sorting: BrowseSorting, actions: BrowseActions) {
    Row(
        modifier = Modifier.fillMaxWidth().height(34.dp).padding(horizontal = TableInset).hairline(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        columns.forEach { column ->
            val interactions = remember { MutableInteractionSource() }
            val hovered by interactions.collectIsHoveredAsState()
            val active = sorting.field == column.sort
            Row(
                modifier = cell(column)
                    .fillMaxHeight()
                    .hoverable(interactions)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = interactions, indication = null) { actions.onSort(column.sort) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    column.title,
                    color = when {
                        active -> KelmaDesktopColors.TextPrimary
                        hovered -> KelmaDesktopColors.TextSecondary
                        else -> KelmaDesktopColors.TextMuted
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                if (active) {
                    Icon(
                        if (sorting.ascending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                        contentDescription = if (sorting.ascending) "Ascending" else "Descending",
                        tint = KelmaDesktopColors.TextSecondary,
                        modifier = Modifier.padding(start = 4.dp).size(13.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopBrowseRow(
    row: BrowseCardRow,
    columns: List<BrowseColumn>,
    nowMillis: Long,
    selected: Boolean,
    /** A click, with the keys held (⌘/Ctrl or Shift add to the selection). */
    onClick: (PointerKeyboardModifiers) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val window = LocalWindowInfo.current
    val hovered by interactions.collectIsHoveredAsState()
    val accent = KelmaDesktopColors.Gold
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .let { if (selected || hovered) it.highlight(selected) else it }
            .drawBehind { if (selected) drawRect(accent, size = size.copy(width = 3.dp.toPx())) }
            .hairline()
            .hoverable(interactions)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactions, indication = null) { onClick(window.keyboardModifiers) }
            .padding(horizontal = TableInset)
            .testTag("browse-row-${row.cardId}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val stateShown = BrowseColumn.State in columns
        columns.forEach { column -> RowCell(column, row, nowMillis, stateShown) }
    }
}

@Composable
private fun RowScope.RowCell(column: BrowseColumn, row: BrowseCardRow, nowMillis: Long, stateShown: Boolean) {
    val modifier = cell(column).padding(end = 14.dp)
    when (column) {
        BrowseColumn.Question -> Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            if (!stateShown) {
                BrowseStateDot(row.state, desktop = true)
                Spacer(Modifier.width(10.dp))
            }
            CellText(browsePreview(row.question), KelmaDesktopColors.TextPrimary, Modifier, FontWeight.Medium)
        }
        BrowseColumn.Answer -> CellText(browsePreview(row.answer), KelmaDesktopColors.TextSecondary, modifier)
        BrowseColumn.Deck -> CellText(deckLeafName(row.deck), KelmaDesktopColors.TextSecondary, modifier)
        BrowseColumn.State -> Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            BrowseStateDot(row.state, desktop = true)
            Spacer(Modifier.width(8.dp))
            CellText(row.state.label, KelmaDesktopColors.TextSecondary, Modifier)
        }
        BrowseColumn.Due -> CellText(
            if (stateShown) row.dueMillis?.let { browseDueLabel(it, nowMillis) }.orEmpty()
            else browseWhenLabel(row, nowMillis),
            if (browseIsDue(row.dueMillis, nowMillis)) KelmaDesktopColors.Due else KelmaDesktopColors.TextSecondary,
            modifier,
        )
        BrowseColumn.Added -> CellText(
            row.createdAtMillis?.let { browseDayLabel(it, nowMillis) }.orEmpty(),
            KelmaDesktopColors.TextMuted,
            modifier,
        )
        BrowseColumn.Tags -> CellText(row.tags.joinToString(" · "), KelmaDesktopColors.TextMuted, modifier)
    }
}

@Composable
private fun CellText(text: String, color: Color, modifier: Modifier, weight: FontWeight = FontWeight.Normal) {
    Text(
        text,
        modifier = modifier,
        color = color,
        fontSize = 13.sp,
        fontWeight = weight,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A one-pixel line under this row, in the border colour. */
@Composable
private fun Modifier.hairline(): Modifier {
    val color = KelmaDesktopColors.Border.copy(alpha = 0.55f)
    return drawBehind {
        drawLine(color, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), strokeWidth = 1f)
    }
}

@Composable
private fun Modifier.highlight(selected: Boolean): Modifier {
    val color = if (selected) KelmaDesktopColors.SurfaceHigh else KelmaDesktopColors.Surface
    return drawBehind { drawRect(color) }
}
