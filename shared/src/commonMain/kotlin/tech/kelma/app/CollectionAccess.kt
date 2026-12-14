package tech.kelma.app

/** What the assistant and plugins read: the collection as the learner sees it, plus local scheduling state. */
internal data class CollectionSnapshot(
    val collection: SyncedCollection,
    val schedules: Map<Long, LocalCardSchedule> = emptyMap(),
    val dueDateOverrides: Map<Long, Long> = emptyMap(),
    val buriedCardIds: Set<Long> = emptySet(),
    val buriedNoteGuids: Set<String> = emptySet(),
    val cardFlags: Map<Long, Int> = emptyMap(),
    val deckOptions: Map<String, DeckOptions> = emptyMap(),
    val defaultDeckOptions: DeckOptions = DeckOptions(),
    val nowMillis: Long,
    /** Card prerequisites in force (ReviewFrontier.kt). */
    val cardLinks: Set<CardLink> = emptySet(),
    /** When each note last changed on this device, until the change syncs. */
    val noteChangedAtMillis: Map<String, Long> = emptyMap(),
    /** Where the learner's study day starts, which answers' due days follow. */
    val studyDayPolicy: AccountStudyDayPolicy = AccountStudyDayPolicy(),
    val deckPresets: DeckPresetState = DeckPresetState(),
    /** Today's answers, which the daily limits count down from. */
    val studiedTodayByDeck: Map<String, DeckStudyCounts> = emptyMap(),
    val studiedCardOrdsByNoteToday: Map<String, Set<Int>> = emptyMap(),
) {
    fun optionsFor(deckName: String): DeckOptions =
        deckOptions.entries.firstOrNull { it.key.equals(deckName, ignoreCase = true) }?.value ?: defaultDeckOptions

    /** Cards held back until their prerequisites are answered (ReviewFrontier.kt). */
    val waitingCardIds: Set<Long>
        get() = CardPrerequisites(collection, cardLinks, schedules, deckOptions).waitingCardIds

    /** Each deck's counts for today, subdecks included, and with [loadQueue] its queue: as the deck list has them. */
    fun deckSummaries(names: List<String>, loadQueue: Boolean = false): List<DeckSummary> {
        val waiting = waitingCardIds
        val cards = collection.cards.values.toList()
        return names.map { name ->
            collection.projectDeckCards(
                name = name,
                deckCards = cards.filter { it.deckName.isDeckOrDescendantOf(name) },
                localSchedules = schedules,
                nowMillis = nowMillis,
                deckOptions = deckOptions,
                studiedTodayByDeck = studiedTodayByDeck,
                studiedCardOrdsByNoteToday = studiedCardOrdsByNoteToday,
                buriedCardIds = buriedCardIds,
                buriedNoteGuids = buriedNoteGuids,
                dueDateOverrides = dueDateOverrides,
                studyDayPolicy = studyDayPolicy,
                loadQueue = loadQueue,
                waitingCardIds = waiting,
            )
        }
    }
}

internal data class CollectionSearchPage(val rows: List<BrowseCardRow>, val totalCards: Int)

/** One answer from the immutable review history (confirmed or still waiting to sync). */
internal data class CollectionReview(
    val noteGuid: String,
    val cardOrd: Int,
    val reviewedAtMillis: Long,
    val rating: Rating,
    val takenMillis: Long = 0,
    /** The interval it set and the one before, in days, once KelmaSync knows them (Anki's history has them). */
    val intervalDays: Int = 0,
    val previousIntervalDays: Int = 0,
    /** Anki's review kind (0 learning, 1 review, 2 relearning, 3 early, 4 manual), when known. */
    val kind: Int? = null,
)

/**
 * The only way the assistant and plugins touch the collection. Reads are snapshots; every write is one of the
 * app's existing transactional, outboxed operations, so applied changes sync like manual edits.
 */
internal interface CollectionAccess {
    suspend fun snapshot(): CollectionSnapshot

    /** The learner's word languages (lexicon codes): those KelmaSync has words in, pulled before, or added here. */
    suspend fun wordLanguages(): List<String> = emptyList()

    /**
     * A language's words in force (KelmaSync's with this device's operations on top) and the cards of the notes they
     * link to, as this device schedules them (WordStore.kt).
     */
    suspend fun words(language: String): tech.kelma.app.words.WordData = tech.kelma.app.words.WordData()

    /** Records word operations, sent to KelmaSync at the next sync; each one's result (a refused one says why). */
    suspend fun wordOperations(
        operations: List<tech.kelma.app.words.WordOperation>,
    ): List<tech.kelma.app.words.WordOperationResult> = emptyList()

    /** Cards matching a Kelma search query, in a stable order. */
    suspend fun search(query: String, offset: Int, limit: Int): CollectionSearchPage

    suspend fun reviews(): List<CollectionReview>

    suspend fun addNotes(drafts: List<NewNoteDraft>): List<CreatedNote>

    suspend fun deleteNotes(noteGuids: List<String>)

    suspend fun updateNotes(updates: List<NoteContent>)

    suspend fun moveCards(cards: List<SyncCard>, deckName: String)

    /** Saves a note type as its editor does; [fieldMap] moves notes' contents when fields were added, moved or cut. */
    suspend fun saveNotetype(notetype: SyncNotetype, fieldMap: NotetypeFieldMap? = null)

    /** Deletes a note type no note uses, as the Note types screen does. */
    suspend fun deleteNotetype(notetypeId: Long)

    suspend fun createDeck(name: String)

    suspend fun renameDeck(from: String, to: String)

    /** Saves a deck's options as the Options screen does: into its preset (all its decks), or the deck's own. */
    suspend fun saveDeckOptions(deckName: String, options: DeckOptions)

    /** Makes a deck options preset; returns its id. */
    suspend fun createPreset(name: String, options: DeckOptions): String

    /** Makes a preset with another one's options; returns its id. */
    suspend fun clonePreset(sourceId: String, name: String): String

    suspend fun updatePreset(id: String, options: DeckOptions)

    suspend fun renamePreset(id: String, name: String)

    /** Deletes a preset; its decks keep its options as their own. */
    suspend fun deletePreset(id: String)

    /** Has a deck use a preset, or (null) its own options again. */
    suspend fun assignPreset(deckName: String, presetId: String?)

    suspend fun setStudyState(cards: List<SyncCard>, state: CardStudyState)

    suspend fun buryCards(cardIds: List<Long>)

    suspend fun unburyCards(cardIds: List<Long>)

    suspend fun setFlags(flags: Map<Long, Int>)

    /** Answers a card, as the reviewer records an answer. */
    suspend fun answer(card: SyncCard, rating: Rating, takenMillis: Long)

    /** Undoes the newest answer in [deckName], as the reviewer's Undo does; false when there's none to undo. */
    suspend fun undoLastAnswer(deckName: String): Boolean

    /** Reset Card: each card starts again as new. */
    suspend fun resetCards(cardIds: List<Long>)

    /** Set Due Date: each card is due on the UTC day starting at [dueAtMillis]. */
    suspend fun setDueDate(cardIds: List<Long>, dueAtMillis: Long)

    suspend fun deleteDeck(name: String)

    /** Links or unlinks cards as prerequisites; returns the links that changed (refuses loops). */
    suspend fun setCardLinks(links: Collection<CardLink>, linked: Boolean): Set<CardLink>

    /** Saves a media file under its name, or a new one when the name holds other bytes. */
    suspend fun saveMedia(filename: String, contentType: String, bytes: ByteArray): SavedMedia

    /** A media file's bytes: added here, or downloaded with the collection; null when it isn't on this device. */
    suspend fun readMedia(filename: String): ByteArray?

    /** Withdraws a saved file before it uploads, unless a note still references it; true when it did. */
    suspend fun withdrawMedia(filename: String): Boolean

    /** The collection, or the deck [CollectionExportOptions.deckName], as the Export dialog writes it. */
    suspend fun export(options: CollectionExportOptions): CollectionExportFile

    /** Imports a file (an Anki package, Kelma's JSON or text) as the Import dialog does with what it first shows. */
    suspend fun import(document: InterchangeDocument): CollectionImportResult
}

/** Where a staged file was saved, and whether saving added it (false: the collection already had it). */
internal data class SavedMedia(val filename: String, val added: Boolean)

/** A note's complete fields and tags (edits always write both). */
internal data class NoteContent(val noteGuid: String, val fields: List<String>, val tags: List<String>)
