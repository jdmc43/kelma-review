package tech.kelma.app

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun DesktopBrowseScreen(state: BrowseUiState, actions: BrowseActions, syncing: Boolean) {
    var confirmDelete by remember { mutableStateOf<BrowseCardRow?>(null) }
    var prerequisitesCardId by remember { mutableStateOf<Long?>(null) }
    var formattingNotetypeId by remember { mutableStateOf<Long?>(null) }
    var editingId by remember { mutableStateOf<Long?>(null) }
    val browseListState = rememberLazyListState()
    BrowsePagingEffect(browseListState, state.rows.size, state.hasMore, actions.onLoadMore)
    LaunchedEffect(state.query.text, state.sorting) { browseListState.scrollToItem(0) }
    LaunchedEffect(state.selected?.cardId) { editingId = null }
    val keys = rememberBrowseKeys(state, actions, browseListState) { editingId != null }
    LaunchedEffect(Unit) { keys.focus.requestFocus() }

    Surface(modifier = Modifier.fillMaxSize().then(keys.modifier), color = KelmaDesktopColors.Background) {
        Column(modifier = Modifier.safeContentPadding()) {
            DesktopTopToolbar(
                onDecks = actions.onDecks,
                onAdd = actions.onAdd,
                onBrowse = {},
                onOptions = actions.onOptions,
                onSync = actions.onSync,
                syncing = syncing,
                activeItem = "Browse",
            )
            Row(modifier = Modifier.fillMaxSize()) {
                DesktopBrowseSidebar(state, actions)
                VerticalHairline()
                DesktopBrowseResults(state, keys.actions, browseListState, keys.search, Modifier.weight(1f))
                state.selected?.let { selected ->
                    VerticalHairline()
                    DesktopBrowseDetail(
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
    }
    prerequisitesCardId?.let { CardPrerequisitesDialog(it) { prerequisitesCardId = null } }
    formattingNotetypeId?.let { FormattingRulesDialog(it) { formattingNotetypeId = null } }

    confirmDelete?.let { row ->
        DeleteNoteDialog(
            row = row,
            surface = KelmaDesktopColors.Surface,
            textPrimary = KelmaDesktopColors.TextPrimary,
            textSecondary = KelmaDesktopColors.TextSecondary,
            accent = KelmaDesktopColors.Gold,
            onConfirm = { actions.onDelete(row); confirmDelete = null },
            onDismiss = { confirmDelete = null },
        )
    }
}

@Composable
private fun VerticalHairline() {
    Box(Modifier.width(1.dp).fillMaxHeight().background(KelmaDesktopColors.Border))
}

/** The selected card: how it looks, when it comes back, and what can be done with it. */
@Composable
private fun DesktopBrowseDetail(
    row: BrowseCardRow,
    state: BrowseUiState,
    actions: BrowseActions,
    editing: Boolean,
    onStartEdit: () -> Unit,
    onStopEdit: () -> Unit,
    onDelete: () -> Unit,
    onPrerequisites: () -> Unit,
    onFormatting: (Long) -> Unit,
) {
    Column(
        modifier = Modifier
            .width(380.dp)
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .testTag("browse-detail"),
    ) {
        if (editing) {
            state.selectedEdit?.let { target ->
                BrowseInlineEditor(
                    target = target,
                    titleColor = KelmaDesktopColors.TextMuted,
                    textSecondary = KelmaDesktopColors.TextSecondary,
                    accent = KelmaDesktopColors.Gold,
                    surfaceColor = KelmaDesktopColors.Surface,
                    borderColor = KelmaDesktopColors.Border,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = 14.dp,
                    onAttach = actions.onAttach,
                    onSave = actions.onSaveEdit,
                    onSaved = onStopEdit,
                    onCancel = onStopEdit,
                )
            }
            return@Column
        }
        if (state.selection.count > 1) {
            Text(
                "${state.selection.count} cards selected · showing this one",
                color = KelmaDesktopColors.TextMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 8.dp).testTag("browse-selection-count"),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                deckTrail(row.deck),
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                color = KelmaDesktopColors.TextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DetailButton("Edit", Icons.Rounded.Edit, onClick = onStartEdit)
        }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            color = KelmaDesktopColors.Surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, KelmaDesktopColors.Border),
        ) {
            Column(Modifier.padding(16.dp)) {
                state.selectedCard?.let { card ->
                    BrowseCardPreview(
                        card = card,
                        labelColor = KelmaDesktopColors.TextMuted,
                        dividerColor = KelmaDesktopColors.Border,
                        frontStyle = TextStyle(
                            fontSize = 15.sp,
                            color = KelmaDesktopColors.TextPrimary,
                            fontWeight = FontWeight.Medium,
                        ),
                        backStyle = TextStyle(fontSize = 14.sp, color = KelmaDesktopColors.TextSecondary),
                    )
                }
            }
        }
        Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DetailFact("Stage") {
                BrowseStateDot(row.state, desktop = true)
                FactText(row.state.label, Modifier.padding(start = 8.dp))
            }
            LocalCardPrerequisites.current?.model?.waitingLabel(row.cardId)?.let { waiting ->
                DetailFact("Waiting for") { FactText(waiting) }
                KelmaTip(Tip.Waiting)
            }
            row.dueMillis?.let { due ->
                DetailFact("Due") { FactText(browseDueLabel(due, state.nowMillis), detail = browseFullDate(due)) }
            }
            row.createdAtMillis?.let { added ->
                DetailFact("Added") { FactText(browseDayLabel(added, state.nowMillis), detail = browseFullDate(added)) }
            }
            LocalNoteWords.current[row.noteGuid]?.let { words ->
                DetailFact("Teaches") { FactText(words.joinToString(" · ")) }
            }
            DetailFact("Note type") { FactText(row.notetype) }
            DetailFact("Tags") { FactText(row.tags.joinToString(" · ") { "#$it" }.ifBlank { "None" }) }
        }
        Spacer(Modifier.height(22.dp))
        DesktopGoldButton(label = "Study this deck", width = 340.dp, height = 42.dp) { actions.onStudyDeck(row.deck) }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DetailButton("Prerequisites", Icons.Rounded.AccountTree, onClick = onPrerequisites)
            state.selectedEdit?.notetypeId?.let { notetypeId ->
                DetailButton("Formatting", Icons.Rounded.FormatColorText, onClick = { onFormatting(notetypeId) })
            }
            if (row.isLocal) DetailButton("Delete", Icons.Rounded.Delete, destructive = true, onClick = onDelete)
        }
        Text(
            "Card ID ${row.cardId}",
            modifier = Modifier.padding(top = 20.dp),
            color = KelmaDesktopColors.TextMuted.copy(alpha = 0.8f),
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun DetailFact(label: String, value: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(92.dp), color = KelmaDesktopColors.TextMuted, fontSize = 12.sp)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { value() }
    }
}

@Composable
private fun FactText(text: String, modifier: Modifier = Modifier, detail: String? = null) {
    Text(text, modifier = modifier, color = KelmaDesktopColors.TextPrimary, fontSize = 13.sp)
    detail?.let {
        Text(
            "  ·  $it",
            color = KelmaDesktopColors.TextMuted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailButton(label: String, icon: ImageVector, destructive: Boolean = false, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val content = if (destructive) KelmaColors.Bad else KelmaDesktopColors.TextSecondary
    Surface(
        modifier = Modifier
            .height(32.dp)
            .hoverable(interactions)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick),
        color = if (hovered) KelmaDesktopColors.SurfaceHigh else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, KelmaDesktopColors.Border),
    ) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(14.dp))
            Text(
                label,
                modifier = Modifier.padding(start = 6.dp),
                color = content,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
