package tech.kelma.app

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The desktop browser's keys: ↑ and ↓ move through the cards (also while typing a search), Esc closes the card
 * and then clears the search, and ⌘F or Ctrl+F goes to the search. Nothing is taken while a note is being edited.
 */
internal class DesktopBrowseKeys(
    val focus: FocusRequester,
    val search: FocusRequester,
    val modifier: Modifier,
    /** The browser's actions, with a click on a row keeping the keys here. */
    val actions: BrowseActions,
)

@Composable
internal fun rememberBrowseKeys(
    state: BrowseUiState,
    actions: BrowseActions,
    listState: LazyListState,
    editing: () -> Boolean,
): DesktopBrowseKeys {
    val focus = remember { FocusRequester() }
    val search = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val modifier = Modifier.focusRequester(focus).focusable().onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || editing()) return@onPreviewKeyEvent false
        when {
            event.key == Key.F && (event.isMetaPressed || event.isCtrlPressed) -> {
                search.requestFocus()
                true
            }
            event.key == Key.DirectionDown -> moveSelection(state, actions, listState, scope, step = 1)
            event.key == Key.DirectionUp -> moveSelection(state, actions, listState, scope, step = -1)
            event.key == Key.Escape && state.selected != null -> {
                actions.onSelect(null)
                true
            }
            event.key == Key.Escape && state.query.text.isNotEmpty() -> {
                actions.onQueryChange(TextFieldValue())
                true
            }
            else -> false
        }
    }
    val keptActions = actions.copy(
        onSelect = { cardId ->
            actions.onSelect(cardId)
            focus.requestFocus()
        },
    )
    return DesktopBrowseKeys(focus, search, modifier, keptActions)
}

private fun moveSelection(
    state: BrowseUiState,
    actions: BrowseActions,
    listState: LazyListState,
    scope: CoroutineScope,
    step: Int,
): Boolean {
    val rows = state.rows
    if (rows.isEmpty()) return false
    val current = rows.indexOfFirst { it.cardId == state.selected?.cardId }
    val next = if (current < 0) 0 else (current + step).coerceIn(0, rows.lastIndex)
    actions.onSelect(rows[next].cardId)
    scope.launch {
        val layout = listState.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == next }
        when {
            item == null || item.offset < 0 -> listState.scrollToItem(next)
            item.offset + item.size > layout.viewportEndOffset ->
                listState.animateScrollBy((item.offset + item.size - layout.viewportEndOffset).toFloat())
        }
    }
    return true
}
