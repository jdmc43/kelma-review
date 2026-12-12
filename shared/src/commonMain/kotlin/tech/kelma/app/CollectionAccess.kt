package tech.kelma.app

/** What the assistant and plugins read: the collection as the learner sees it, plus local scheduling state. */
internal data class CollectionSnapshot(
    val collection: SyncedCollection,
    val schedules: Map<Long, LocalCardSchedule> = emptyMap(),
    val dueDateOverrides: Map<Long, Long> = emptyMap(),
    val buriedCardIds: Set<Long> = emptySet(),
    val cardFlags: Map<Long, Int> = emptyMap(),
    val deckOptions: Map<String, DeckOptions> = emptyMap(),
    val defaultDeckOptions: DeckOptions = DeckOptions(),
    val nowMillis: Long,
    /** Card prerequisites in force (ReviewFrontier.kt). */
    val cardLinks: Set<CardLink> = emptySet(),
    /** When each note last changed on this device, until the change syncs. */
    val noteChangedAtMillis: Map<String, Long> = emptyMap(),
) {
    fun optionsFor(deckName: String): DeckOptions =
        deckOptions.entries.firstOrNull { it.key.equals(deckName, ignoreCase = true) }?.value ?: defaultDeckOptions
}

internal data class CollectionSearchPage(val rows: List<BrowseCardRow>, val totalCards: Int)

/** One answer from the immutable review history (confirmed or still waiting to sync). */
internal data class CollectionReview(
    val noteGuid: String,
    val cardOrd: Int,
    val reviewedAtMillis: Long,
    val rating: Rating,
)

/**
 * The only way the assistant and plugins touch the collection. Reads are snapshots; every write is one of the
 * app's existing transactional, outboxed operations, so applied changes sync like manual edits.
 */
internal interface CollectionAccess {
    suspend fun snapshot(): CollectionSnapshot

    /** Cards matching a Kelma search query, in a stable order. */
    suspend fun search(query: String, offset: Int, limit: Int): CollectionSearchPage

    suspend fun reviews(): List<CollectionReview>

    suspend fun addNotes(drafts: List<NewNoteDraft>): List<CreatedNote>

    suspend fun deleteNotes(noteGuids: List<String>)

    suspend fun updateNotes(updates: List<NoteContent>)

    suspend fun moveCards(cards: List<SyncCard>, deckName: String)

    suspend fun saveNotetype(notetype: SyncNotetype)

    suspend fun createDeck(name: String)

    suspend fun renameDeck(from: String, to: String)

    suspend fun saveDeckOptions(deckName: String, options: DeckOptions)

    suspend fun setStudyState(cards: List<SyncCard>, state: CardStudyState)

    suspend fun buryCards(cardIds: List<Long>)

    suspend fun unburyCards(cardIds: List<Long>)

    suspend fun setFlags(flags: Map<Long, Int>)

    /** Links or unlinks cards as prerequisites; returns the links that changed (refuses loops). */
    suspend fun setCardLinks(links: Collection<CardLink>, linked: Boolean): Set<CardLink>

    /** Saves a media file under its name, or a new one when the name holds other bytes. */
    suspend fun saveMedia(filename: String, contentType: String, bytes: ByteArray): SavedMedia

    /** A media file's bytes: added here, or downloaded with the collection; null when it isn't on this device. */
    suspend fun readMedia(filename: String): ByteArray?

    /** Withdraws a saved file before it uploads, unless a note still references it. */
    suspend fun withdrawMedia(filename: String)
}

/** Where a staged file was saved, and whether saving added it (false: the collection already had it). */
internal data class SavedMedia(val filename: String, val added: Boolean)

/** A note's complete fields and tags (edits always write both). */
internal data class NoteContent(val noteGuid: String, val fields: List<String>, val tags: List<String>)
