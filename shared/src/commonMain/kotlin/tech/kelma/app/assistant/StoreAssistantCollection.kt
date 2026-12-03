package tech.kelma.app.assistant

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import tech.kelma.app.BrowsePageRequest
import tech.kelma.app.BrowseSorting
import tech.kelma.app.CardLink
import tech.kelma.app.CardPrerequisites
import tech.kelma.app.CardStudyState
import tech.kelma.app.CreatedNote
import tech.kelma.app.DeckOptions
import tech.kelma.app.LocalContentSnapshot
import tech.kelma.app.LocalReviewSnapshot
import tech.kelma.app.NewNoteDraft
import tech.kelma.app.NoteFieldsUpdate
import tech.kelma.app.PersistentCollectionStore
import tech.kelma.app.Rating
import tech.kelma.app.SyncCard
import tech.kelma.app.SyncNotetype
import tech.kelma.app.currentEpochMillis

/**
 * [AssistantCollection] over the app's store. [snapshot] reads the in-memory app state (cheap);
 * every write runs on [dispatcher] and then hands fresh local state to [onChanged] so screens refresh.
 */
internal class StoreAssistantCollection(
    private val store: PersistentCollectionStore,
    private val dispatcher: CoroutineDispatcher,
    private val currentSnapshot: () -> AssistantSnapshot,
    private val onChanged: (LocalContentSnapshot, LocalReviewSnapshot) -> Unit,
    private val now: () -> Long = ::currentEpochMillis,
) : AssistantCollection {
    override suspend fun snapshot(): AssistantSnapshot = withContext(dispatcher) { currentSnapshot() }

    override suspend fun search(query: String, offset: Int, limit: Int): AssistantSearchPage = withContext(dispatcher) {
        val snapshot = currentSnapshot()
        val waiting = if ("is:waiting" in query.lowercase()) {
            CardPrerequisites(snapshot.collection, snapshot.cardLinks, snapshot.schedules, snapshot.deckOptions)
                .waitingCardIds
        } else {
            emptySet()
        }
        val page = store.loadBrowsePage(
            snapshot.collection,
            BrowsePageRequest(query, BrowseSorting(), snapshot.nowMillis, offset, limit, waitingCardIds = waiting),
        )
        AssistantSearchPage(page.rows, page.totalCount)
    }

    override suspend fun reviews(): List<AssistantReview> = withContext(dispatcher) {
        val collection = currentSnapshot().collection
        val retracted = collection.reviewRetractions.keys
        val confirmed = collection.reviews.values.filter { it.reviewId !in retracted }.map { review ->
            AssistantReview(
                review.noteGuid,
                review.cardOrd,
                review.reviewId,
                Rating.entries.getOrElse(review.ease - 1) { Rating.Good },
            )
        }
        val confirmedIds = collection.reviews.keys
        val pending = store.loadLocalReviewExports().filter { it.reviewId !in confirmedIds }.map { review ->
            AssistantReview(review.noteGuid, review.cardOrdinal, review.reviewId, review.rating)
        }
        confirmed + pending
    }

    override suspend fun addNotes(drafts: List<NewNoteDraft>): List<CreatedNote> =
        write { store.contentEditor.addNotes(drafts, now()) }

    override suspend fun deleteNotes(noteGuids: List<String>) = write { store.deleteNotes(noteGuids, now()); Unit }

    override suspend fun updateNotes(updates: List<NoteContent>) = write {
        store.contentEditor.updateNotes(updates.map { NoteFieldsUpdate(it.noteGuid, it.fields, it.tags) }, now())
    }

    override suspend fun moveCards(cards: List<SyncCard>, deckName: String) =
        write { store.contentEditor.moveCards(cards, deckName, now()) }

    override suspend fun saveNotetype(notetype: SyncNotetype) = write { store.contentEditor.saveNotetype(notetype, now()) }

    override suspend fun renameDeck(from: String, to: String) = write { store.renameLocalDeck(from, to, now()); Unit }

    override suspend fun saveDeckOptions(deckName: String, options: DeckOptions) =
        write { store.saveDeckOptions(deckName, options, now()); Unit }

    override suspend fun setStudyState(cards: List<SyncCard>, state: CardStudyState) =
        write { store.setCardsStudyState(cards, state, now()); Unit }

    override suspend fun buryCards(cardIds: List<Long>) = write { store.buryCards(cardIds, now()); Unit }

    override suspend fun unburyCards(cardIds: List<Long>) = write { store.unburyCards(cardIds, now()); Unit }

    override suspend fun setFlags(flags: Map<Long, Int>) = write { store.setCardFlags(flags, now()) }

    override suspend fun setCardLinks(links: Collection<CardLink>, linked: Boolean): Set<CardLink> = write {
        val before = store.loadLocalContent().cardLinks
        val after = store.setCardLinks(links, linked, now()).cardLinks
        if (linked) after - before else before - after
    }

    override suspend fun saveMedia(media: StagedMedia): SavedMedia = write {
        store.saveMediaAttachment(media.filename, media.contentType, media.bytes, now()).let { SavedMedia(it.filename, it.added) }
    }

    override suspend fun withdrawMedia(filename: String) {
        val referenced = snapshot().collection.notes.values.any { note -> note.fields.any { filename in it } }
        if (!referenced) write { store.withdrawPendingMedia(filename) }
    }

    private suspend fun <T> write(operation: () -> T): T {
        val (result, content, reviews) = withContext(dispatcher) {
            val value = operation()
            Triple(value, store.loadLocalContent(), store.loadLocalReviews(now()))
        }
        onChanged(content, reviews)
        return result
    }
}
