package tech.kelma.app.words

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.kelma.app.LocalCardSchedule
import tech.kelma.app.SyncedCollection
import tech.kelma.app.randomUuidString

/** A language in the Words view: its code, its own name, and how many of the learner's words it has. */
internal data class WordsLanguageItem(val code: String, val name: String, val words: Int)

internal data class WordsState(
    val languages: List<WordsLanguageItem> = emptyList(),
    val language: String? = null,
    /** Reading or downloading the language's word list. */
    val loading: Boolean = false,
    val error: String? = null,
    val net: WordNet? = null,
    val data: WordData = WordData(),
    val overview: WordsOverview? = null,
    val notes: NoteLookup = NoteLookup { null },
    /** The learner's languages have been read (an empty list then means there are none). */
    val languagesRead: Boolean = false,
)

/**
 * The Words view's state: the learner's languages, the chosen one's word list and words with this device's cards,
 * and their operations (recorded here, sent at the next sync). Work runs on [worker], never during composition.
 */
internal class WordsController(
    private val store: WordStore,
    private val lexicon: WordLexicon,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val onChanged: () -> Unit,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    private val mutableState = MutableStateFlow(WordsState())
    val state: StateFlow<WordsState> = mutableState
    private var collection = SyncedCollection()
    private var schedules: Map<Long, LocalCardSchedule> = emptyMap()
    private var loading: Job? = null

    /** The collection or its schedules changed (a review, a sync): states follow. */
    fun update(collection: SyncedCollection, schedules: Map<Long, LocalCardSchedule>) {
        this.collection = collection
        this.schedules = schedules
        reload()
    }

    // A read or write the database refuses (busy past its timeout, full disk) is shown, never thrown out of the
    // view's scope (which closed the app).
    private fun launchSafely(block: suspend () -> Unit): Job = scope.launch {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutableState.value = mutableState.value.copy(
                loading = false,
                error = "Your lemmas couldn't be read or saved (${failure.message ?: "database error"}). Try again.",
            )
        }
    }

    /** Reads everything again (the view opened, words arrived from KelmaSync). */
    fun reload() {
        loading?.cancel()
        loading = launchSafely {
            val languages = withContext(worker) { languages() }
            val chosen = mutableState.value.language?.takeIf { code -> languages.any { it.code == code } } ?: languages.firstOrNull()?.code
            mutableState.value = mutableState.value.copy(languages = languages, language = chosen, languagesRead = true)
            chosen?.let { load(it) }
        }
    }

    fun select(code: String) {
        if (code == mutableState.value.language) return
        mutableState.value = mutableState.value.copy(language = code, overview = null, net = null, error = null)
        loading?.cancel()
        loading = launchSafely { load(code) }
    }

    /** A language added on this device (before it has words). */
    fun addLanguage(code: String) {
        launchSafely {
            withContext(worker) { store.addLanguage(code, clock()) }
            mutableState.value = mutableState.value.copy(language = code)
            onChanged()
            reload()
        }
    }

    private fun languages(): List<WordsLanguageItem> {
        // A language synced but empty (its words moved to a dialect, or never had any) shows only once added here.
        val added = store.addedLanguages().toSet() + store.pending().map { it.language }
        val codes = (store.cursors().keys + added).filter { lexiconLanguage(it) != null }.distinct()
        return codes.mapNotNull { code ->
            val data = store.effective(code)
            val empty = data.marks.isEmpty() && data.links.isEmpty() && data.forms.isEmpty() &&
                data.userLemmas.isEmpty() && data.meanings.isEmpty()
            if (empty && code !in added) return@mapNotNull null
            // (As "All lemmas" counts: ignored lemmas aside.)
            val count = lemmaStates(data.copy(cards = wordCards(collection, schedules, data.links.map { it.note }.toSet())))
                .count { it.value.state != WordStage.Ignored && !isGrammarLemma(it.key) }
            WordsLanguageItem(code, lexiconLanguage(code)?.name ?: code, count)
        }.sortedWith(compareByDescending<WordsLanguageItem> { it.words }.thenBy { LexiconLanguages.indexOfFirst { l -> l.code == it.code } })
    }

    private suspend fun load(code: String) {
        val downloading = !lexicon.cached(code)
        mutableState.value = mutableState.value.copy(loading = true, error = null)
        try {
            val net = lexicon.net(code)
            val (data, overview) = withContext(worker) { compute(code, net) }
            if (mutableState.value.language != code) return
            mutableState.value = mutableState.value.copy(
                loading = false, net = net, data = data, overview = overview, notes = collectionNotes(collection, schedules),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val name = lexiconLanguage(code)?.english ?: code
            val why = if (downloading) "The $name lemma list couldn't be downloaded (${failure.message}). Connect and try again." else failure.message
            mutableState.value = mutableState.value.copy(loading = false, error = why ?: "The lemmas couldn't be loaded")
        }
    }

    private fun compute(code: String, net: WordNet): Pair<WordData, WordsOverview> {
        val effective = store.effective(code)
        val data = effective.copy(cards = wordCards(collection, schedules, effective.links.map { it.note }.toSet()))
        return data to wordsOverview(code, net, data)
    }

    private fun record(operations: List<WordOperation>) {
        launchSafely {
            withContext(worker) { store.record(operations, clock()) }
            onChanged()
            refreshAfterChange()
        }
    }

    // After the learner's change: the language's words, and every language's count (as All words counts).
    private suspend fun refreshAfterChange() {
        val code = mutableState.value.language ?: return
        val net = mutableState.value.net ?: return
        val (data, overview) = withContext(worker) { compute(code, net) }
        val languages = withContext(worker) { languages() }
        mutableState.value = mutableState.value.copy(data = data, overview = overview, languages = languages)
    }

    private fun operation(op: String, lemma: String, language: String = mutableState.value.language.orEmpty()) =
        WordOperation(randomUuidString(), op, language, lemma)

    /** The learner marks a word (a stage, or ignored), or clears their mark (null). */
    fun mark(lemma: String, stage: WordStage?) = record(
        listOf(
            if (stage == null) operation("unmark", lemma).copy(at = clock()) else operation("mark", lemma).copy(state = stage.id, at = clock()),
        ),
    )

    /** The learner's meaning for a word (blank: cleared). */
    fun setMeaning(lemma: String, meaning: String) {
        val clean = meaning.trim()
        record(listOf(if (clean.isEmpty()) operation("clearMeaning", lemma) else operation("setMeaning", lemma).copy(meaning = clean, source = "you")))
    }

    /** This note teaches this word (Link a card), or no longer does. */
    fun link(lemma: String, note: String, linked: Boolean = true) = record(
        listOf(if (linked) operation("link", lemma).copy(note = note, how = "linker", at = clock()) else operation("unlink", lemma).copy(note = note)),
    )

    /** The decks of the collection, for Link my cards. */
    fun deckNames(): List<String> = collection.cards.values.map { it.deckName }.distinct().sorted()

    /** Links a deck's cards (null: every deck's) to the words they teach, by the lexicon (Link my cards). */
    suspend fun linkDeckCards(deck: String?): DeckLinkReport? {
        val current = mutableState.value
        val code = current.language ?: return null
        val net = current.net ?: return null
        val (operations, report) = withContext(worker) {
            deckLinkOperations(collection, deck, code, net, store.effective(code), clock(), ::randomUuidString)
        }
        if (operations.isNotEmpty()) {
            withContext(worker) { store.record(operations, clock()) }
            onChanged()
            refreshAfterChange()
        }
        return report
    }

    /** A word in full, from what is loaded (cheap: no I/O). */
    fun detail(row: WordRow): WordDetail? {
        val current = mutableState.value
        val net = current.net ?: return null
        return wordDetail(row, net, current.data, current.notes)
    }

    /** Notes Link a card offers for a word: those whose fields contain it or one of its forms. */
    suspend fun notesFor(detail: WordDetail): List<NoteHit> = withContext(worker) {
        val forms = listOf(detail.row.headword, detail.entry?.lemma.orEmpty()) + detail.entry?.forms?.map { it.form }.orEmpty()
        searchNotes(collection, forms.map(::stripArabicMarks).filter { it.isNotBlank() } + forms).filter { hit ->
            hit.guid !in detail.notes.map { it.guid }
        }
    }
}
