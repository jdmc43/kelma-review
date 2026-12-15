package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import tech.kelma.app.words.DeckLinkReport
import tech.kelma.app.words.WordDetail
import tech.kelma.app.words.WordDisplay
import tech.kelma.app.words.WordScript
import tech.kelma.app.words.WordFilter
import tech.kelma.app.words.WordRow
import tech.kelma.app.words.WordSort
import tech.kelma.app.words.WordsController
import tech.kelma.app.words.WordsState
import tech.kelma.app.words.visible

/** The navigation every Words layout offers. */
internal class WordsNavigation(
    val onDecks: () -> Unit,
    val onAdd: () -> Unit,
    val onBrowse: () -> Unit,
    val onOptions: () -> Unit,
    val onSync: () -> Unit,
    val syncing: Boolean,
)

/** What the Words layouts show and do: the state, the view's choices (filter, sort, search, word) and actions. */
internal class WordsView(
    val state: WordsState,
    val filter: WordFilter,
    val sort: WordSort,
    val query: String,
    val rows: List<WordRow>,
    val detail: WordDetail?,
    val nowMillis: Long,
    val onFilter: (WordFilter) -> Unit,
    val onSort: (WordSort) -> Unit,
    val onQuery: (String) -> Unit,
    val onSelect: (WordRow?) -> Unit,
    val onLanguage: (String) -> Unit,
    val onAddLanguage: (String) -> Unit,
    val onRetry: () -> Unit,
    val actions: WordDetailActions?,
    val decks: () -> List<String>,
    val linkDeck: suspend (String?) -> DeckLinkReport?,
    /** The language's script setting applied to its words (Original, Hybrid, Romanized only). */
    val display: WordDisplay = WordDisplay.Plain,
    val onScript: (WordScript) -> Unit = {},
)

/**
 * Words: the learner's words in a language, by stage, with how much of everyday speech they cover; search by any
 * form, filters, sorts, the most common words to learn next; a word in full (its forms, its cards, why its state)
 * with Mark, Link a card and Make a card. Desktop: a tab between Browse and Options; phones: from the Decks menu.
 */
@Composable
internal fun WordsScreen(
    controller: WordsController,
    navigation: WordsNavigation,
    nowMillis: Long,
    desktop: Boolean = isDesktopApp,
    onMakeCard: (WordDetail, String) -> Unit,
) {
    val state by controller.state.collectAsState()
    var filter by remember { mutableStateOf(WordFilter.All) }
    var sort by remember { mutableStateOf(WordSort.Common) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<WordRow?>(null) }
    LaunchedEffect(state.language) { selected = null }
    val overview = state.overview
    val net = state.net
    // A language written in another script: as written, hybrid or romanized only (this device's choice).
    val script = KelmaWordScriptsState.of(state.language.orEmpty())
    val display = remember(state.language, script, net) { WordDisplay(state.language.orEmpty(), script, net) }
    val rows = remember(overview, filter, sort, query, net, display) {
        val romanOf = if (display.romanizes) { row: WordRow -> display.headwordRoman(row.id, row.headword) } else null
        if (overview == null || net == null) emptyList() else overview.visible(filter, sort, query, net, romanOf)
    }
    // A chosen word as it is now (its state changes with a mark or a review).
    val current = selected?.let { chosen ->
        overview?.byId?.get(chosen.id) ?: chosen.copy(stage = null, from = null, cards = 0, marked = false, notes = emptyList())
    }
    val detail = remember(state, current) { current?.let(controller::detail) }
    val language = state.language.orEmpty()
    val actions = detail?.let { word ->
        WordDetailActions(
            mark = { stage -> controller.mark(word.row.id, stage) },
            setMeaning = { meaning -> controller.setMeaning(word.row.id, meaning) },
            notesToLink = { controller.notesFor(word) },
            link = { note -> controller.link(word.row.id, note) },
            unlink = { note -> controller.link(word.row.id, note, linked = false) },
            makeCard = { onMakeCard(word, language) },
        )
    }
    val view = WordsView(
        state = state, filter = filter, sort = sort, query = query, rows = rows, detail = detail, nowMillis = nowMillis,
        onFilter = { filter = it }, onSort = { sort = it }, onQuery = { query = it }, onSelect = { selected = it },
        onLanguage = controller::select, onAddLanguage = controller::addLanguage, onRetry = controller::reload, actions = actions,
        decks = controller::deckNames, linkDeck = { deck -> controller.linkDeckCards(deck) },
        display = display, onScript = { chosen -> KelmaWordScriptsState.choose(state.language.orEmpty(), chosen) },
    )
    if (desktop) WordsDesktop(view, navigation) else WordsMobile(view, navigation)
}
