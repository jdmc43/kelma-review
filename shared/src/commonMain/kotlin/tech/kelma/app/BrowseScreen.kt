package tech.kelma.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

data class BrowseNoteEdit(
    val noteGuid: String,
    val fields: List<String>,
    val tags: List<String>,
)

data class BrowseEditTarget(
    val row: BrowseCardRow,
    val fieldNames: List<String>,
    val values: List<String>,
    /** The note's type, for its fields' typing conversion. */
    val notetypeId: Long? = null,
)

/** Immutable snapshot the card browser renders from. */
internal data class BrowseUiState(
    val rows: List<BrowseCardRow>,
    val totalCount: Int,
    val query: TextFieldValue,
    val sorting: BrowseSorting,
    val selected: BrowseCardRow?,
    /** Every selected card (desktop: ⌘/Ctrl- or Shift-click), with [selected] the one shown. */
    val selection: BrowseSelection = BrowseSelection(selected?.cardId),
    val selectedCard: ReviewCard?,
    val selectedEdit: BrowseEditTarget?,
    val decks: List<Pair<String, Int>>,
    val tags: List<Pair<String, Int>>,
    val nowMillis: Long,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
) {
    /** "340 cards" that match; blank (keeping its line) until the first page has come, instead of "0 cards". */
    val countLabel: String get() = if (loading && rows.isEmpty()) "" else browseCardCount(totalCount)
}

/** Callbacks the card browser invokes; shared by desktop and mobile. */
internal data class BrowseActions(
    val onQueryChange: (TextFieldValue) -> Unit,
    val onApplyTerm: (String) -> Unit,
    val onSelectDeck: (String?) -> Unit,
    val onSort: (BrowseSort) -> Unit,
    val onSelect: (Long?) -> Unit,
    /** ⌘/Ctrl-click ([range] false) or Shift-click ([range]) on a row. */
    val onSelectMore: (cardId: Long, range: Boolean) -> Unit = { cardId, _ -> onSelect(cardId) },
    val onLoadMore: () -> Unit,
    val onBack: () -> Unit,
    val onDecks: () -> Unit,
    val onSync: () -> Unit,
    val onOpenSync: () -> Unit,
    val onAdd: () -> Unit,
    val onOptions: () -> Unit,
    val onStudyDeck: (String) -> Unit,
    val onAttach: suspend (PickedMediaFile) -> String,
    val onSaveEdit: suspend (BrowseNoteEdit) -> String?,
    val onDelete: (BrowseCardRow) -> Unit,
)

@Composable
fun BrowseScreen(
    collection: SyncedCollection,
    schedules: Map<Long, LocalCardSchedule>,
    nowMillis: Long,
    dueDateOverrides: Map<Long, Long> = emptyMap(),
    syncing: Boolean,
    initialQuery: String = "",
    loadMedia: (String) -> ByteArray? = { null },
    onBack: () -> Unit,
    onDecks: () -> Unit,
    onSync: () -> Unit,
    onOpenSync: () -> Unit = onSync,
    onAdd: () -> Unit,
    onOptions: () -> Unit = {},
    onStudyDeck: (String) -> Unit,
    onAttach: suspend (PickedMediaFile) -> String = { it.filename },
    onSaveEdit: suspend (BrowseNoteEdit) -> String?,
    onDeleteNote: (BrowseCardRow) -> Unit,
) {
    var query by remember(initialQuery) {
        mutableStateOf(TextFieldValue(initialQuery, TextRange(initialQuery.length)))
    }
    var sorting by remember { mutableStateOf(BrowseSorting()) }
    var selection by remember { mutableStateOf(BrowseSelection()) }

    val projection = rememberBrowseProjection(
        collection = collection,
        schedules = schedules,
        dueDateOverrides = dueDateOverrides,
        query = query.text,
        sorting = sorting,
        nowMillis = nowMillis,
    )
    val rowIds = projection.rows.map(BrowseCardRow::cardId)
    val selected = selection.focused?.let { id -> projection.rows.firstOrNull { it.cardId == id } }
    PluginBrowseHook(
        selected = if (selected == null) emptyList() else selection.cards(rowIds),
        select = { cards -> selection = BrowseSelection.of(cards) },
        sort = { sorting = it },
    )
    // Cards from reviewCard() carry media references without bytes; hydrate them
    // off the composition thread so the preview can decode images (the reviewer
    // hydrates the same way). Without this, browse renders "could not be decoded".
    val selectedCard by produceState<ReviewCard?>(null, collection, selected?.cardId) {
        val card = selected?.let { collection.reviewCard(it.cardId) }
        value = if (card != null && card.hasUnloadedMedia()) {
            withContext(Dispatchers.Default) { card.hydrateMedia(loadMedia) }
        } else {
            card
        }
    }
    val selectedEdit = remember(collection, selected?.noteGuid) {
        selected?.let { row ->
            val note = collection.notes[row.noteGuid] ?: return@let null
            val definition = collection.notetypes[note.notetypeId]?.definition ?: JsonObject(emptyMap())
            BrowseEditTarget(
                row = row,
                fieldNames = definition.fieldNames(note.fields.size),
                values = note.fields,
                notetypeId = note.notetypeId,
            )
        }
    }
    val browseDecks = remember(ProjectionIdentity(collection), projection.decks) {
        deckPickerOptions(
            deckNames = collection.deckNames +
                collection.deckRecords.keys +
                collection.cards.values.map(SyncCard::deckName),
            directCardCounts = projection.decks,
        ).map { it.name to it.cardCount }
    }
    val state = BrowseUiState(
        rows = projection.rows,
        totalCount = projection.totalCount,
        query = query,
        sorting = sorting,
        selected = selected,
        selection = selection,
        selectedCard = selectedCard,
        selectedEdit = selectedEdit,
        decks = browseDecks,
        tags = projection.tags,
        nowMillis = nowMillis,
        loading = projection.loading,
        loadingMore = projection.loadingMore,
        hasMore = projection.hasMore,
    )
    val actions = BrowseActions(
        onQueryChange = { query = it },
        onApplyTerm = { term ->
            val merged = toggleQueryTerm(query.text, term)
            query = TextFieldValue(merged, TextRange(merged.length))
        },
        onSelectDeck = { deckName ->
            val updated = setBrowseDeckQuery(query.text, deckName)
            query = TextFieldValue(updated, TextRange(updated.length))
        },
        onSort = { field ->
            sorting = if (sorting.field == field) {
                sorting.copy(ascending = !sorting.ascending)
            } else {
                BrowseSorting(field, ascending = true)
            }
        },
        onSelect = { selection = BrowseSelection(it) },
        onSelectMore = { cardId, range ->
            selection = if (range) selection.ranged(cardId, rowIds) else selection.toggled(cardId)
        },
        onLoadMore = projection.onLoadMore,
        onBack = onBack,
        onDecks = onDecks,
        onSync = onSync,
        onOpenSync = onOpenSync,
        onAdd = onAdd,
        onOptions = onOptions,
        onStudyDeck = onStudyDeck,
        onAttach = onAttach,
        onSaveEdit = onSaveEdit,
        onDelete = onDeleteNote,
    )

    if (isDesktopApp) {
        DesktopBrowseScreen(state, actions, syncing)
    } else {
        MobileBrowseScreen(state, actions, syncing)
    }
}

/**
 * Builds the inline editor target for [cardId] from the displayed collection, returning null when
 * the card or its note is no longer available. The synthetic row carries only what the editor
 * reads (note identity, tags, and notetype name); faces are not rendered.
 */
internal fun SyncedCollection.noteEditTarget(cardId: Long): BrowseEditTarget? {
    val card = cards[cardId] ?: return null
    val note = notes[card.noteGuid] ?: return null
    val notetype = notetypes[note.notetypeId]
    val definition = notetype?.definition ?: JsonObject(emptyMap())
    val row = BrowseCardRow(
        cardId = card.cardId,
        noteGuid = note.guid,
        question = "",
        answer = "",
        deck = card.deckName,
        notetype = notetype?.name ?: "Basic",
        tags = note.tags,
        state = BrowseCardState.New,
        dueMillis = null,
        isLocal = card.cardId < 0,
        createdAtMillis = card.createdAtMillis(),
    )
    return BrowseEditTarget(
        row = row,
        fieldNames = definition.fieldNames(note.fields.size),
        values = note.fields,
        notetypeId = note.notetypeId,
    )
}

/**
 * Renders a card in the detail pane the same way the reviewer does: styled text, images, and
 * playable audio for both faces, separated by labeled dividers.
 */
@Composable
fun BrowseCardPreview(
    card: ReviewCard,
    labelColor: Color,
    dividerColor: Color,
    frontStyle: TextStyle,
    backStyle: TextStyle,
) {
    val audioPlayer = remember { createAudioPlayer() }
    DisposableEffect(audioPlayer) { onDispose { audioPlayer.close() } }
    LaunchedEffect(card.id) { audioPlayer.stop() }
    Column {
        Text("Front", color = labelColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        RichOrFallbackCardFace(
            html = card.frontHtml,
            css = card.cardCss,
            text = card.front,
            audio = card.frontAudio,
            images = card.frontImages,
            blocks = card.frontBlocks,
            textStyle = frontStyle,
            desktop = isDesktopApp,
            onPlayAudio = audioPlayer::play,
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = dividerColor)
        Text("Back", color = labelColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        RichOrFallbackCardFace(
            html = card.backHtml,
            css = card.cardCss,
            text = card.back,
            audio = card.backAudio,
            images = card.backImages,
            blocks = card.backBlocks,
            textStyle = backStyle,
            desktop = isDesktopApp,
            onPlayAudio = audioPlayer::play,
        )
    }
}

@Composable
fun DeleteNoteDialog(
    row: BrowseCardRow,
    surface: Color,
    textPrimary: Color,
    textSecondary: Color,
    accent: Color,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surface,
        title = { Text("Delete note?", color = textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                "“${row.question}” and its cards, schedules, and review history on this device will be removed.",
                color = textSecondary,
                fontSize = 14.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Delete", color = KelmaColors.Bad, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = accent, fontWeight = FontWeight.Medium)
            }
        },
    )
}
