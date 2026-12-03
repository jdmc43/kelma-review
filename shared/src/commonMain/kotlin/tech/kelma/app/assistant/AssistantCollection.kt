package tech.kelma.app.assistant

import tech.kelma.app.BrowseCardRow
import tech.kelma.app.CardLink
import tech.kelma.app.CardStudyState
import tech.kelma.app.CreatedNote
import tech.kelma.app.DeckOptions
import tech.kelma.app.LocalCardSchedule
import tech.kelma.app.NewNoteDraft
import tech.kelma.app.Rating
import tech.kelma.app.SyncCard
import tech.kelma.app.SyncNotetype
import tech.kelma.app.SyncedCollection

/** What the tools read: the collection as the learner sees it, plus local scheduling state. */
internal data class AssistantSnapshot(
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
) {
    fun optionsFor(deckName: String): DeckOptions =
        deckOptions.entries.firstOrNull { it.key.equals(deckName, ignoreCase = true) }?.value ?: defaultDeckOptions
}

internal data class AssistantSearchPage(val rows: List<BrowseCardRow>, val totalCards: Int)

/** One answer from the immutable review history (confirmed or still waiting to sync). */
internal data class AssistantReview(
    val noteGuid: String,
    val cardOrd: Int,
    val reviewedAtMillis: Long,
    val rating: Rating,
)

/**
 * The only way the assistant touches the collection. Reads are snapshots; every write is one of the
 * app's existing transactional, outboxed operations, so applied changes sync like manual edits.
 */
internal interface AssistantCollection {
    suspend fun snapshot(): AssistantSnapshot

    /** Cards matching a Kelma search query, in a stable order. */
    suspend fun search(query: String, offset: Int, limit: Int): AssistantSearchPage

    suspend fun reviews(): List<AssistantReview>

    suspend fun addNotes(drafts: List<NewNoteDraft>): List<CreatedNote>

    suspend fun deleteNotes(noteGuids: List<String>)

    suspend fun updateNotes(updates: List<NoteContent>)

    suspend fun moveCards(cards: List<SyncCard>, deckName: String)

    suspend fun saveNotetype(notetype: SyncNotetype)

    suspend fun renameDeck(from: String, to: String)

    suspend fun saveDeckOptions(deckName: String, options: DeckOptions)

    suspend fun setStudyState(cards: List<SyncCard>, state: CardStudyState)

    suspend fun buryCards(cardIds: List<Long>)

    suspend fun unburyCards(cardIds: List<Long>)

    suspend fun setFlags(flags: Map<Long, Int>)

    /** Links or unlinks cards as prerequisites; returns the links that changed (refuses loops). */
    suspend fun setCardLinks(links: Collection<CardLink>, linked: Boolean): Set<CardLink>

    /** Saves a media file under its name, or a new one when the name holds other bytes. */
    suspend fun saveMedia(media: StagedMedia): SavedMedia

    /** Withdraws a saved file before it uploads, unless a note still references it. */
    suspend fun withdrawMedia(filename: String)
}

/** Where a staged file was saved, and whether saving added it (false: the collection already had it). */
internal data class SavedMedia(val filename: String, val added: Boolean)

/** A note's complete fields and tags (edits always write both). */
internal data class NoteContent(val noteGuid: String, val fields: List<String>, val tags: List<String>)
