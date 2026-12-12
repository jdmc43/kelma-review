package tech.kelma.app

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [CollectionAccess] over the app's store. [snapshot] reads the in-memory app state (cheap);
 * every write runs on [dispatcher] and then hands fresh local state to [onChanged] so screens refresh.
 */
internal class StoreCollectionAccess(
    private val store: PersistentCollectionStore,
    private val dispatcher: CoroutineDispatcher,
    private val currentSnapshot: () -> CollectionSnapshot,
    private val onChanged: (LocalContentSnapshot, LocalReviewSnapshot) -> Unit,
    private val now: () -> Long = ::currentEpochMillis,
) : CollectionAccess {
    override suspend fun snapshot(): CollectionSnapshot = withContext(dispatcher) { currentSnapshot() }

    override suspend fun search(query: String, offset: Int, limit: Int): CollectionSearchPage =
        withContext(dispatcher) {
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
            CollectionSearchPage(page.rows, page.totalCount)
        }

    override suspend fun reviews(): List<CollectionReview> = withContext(dispatcher) {
        val collection = currentSnapshot().collection
        val retracted = collection.reviewRetractions.keys
        val confirmed = collection.reviews.values.filter { it.reviewId !in retracted }.map { review ->
            CollectionReview(
                review.noteGuid,
                review.cardOrd,
                review.reviewId,
                Rating.entries.getOrElse(review.ease - 1) { Rating.Good },
                takenMillis = review.takenMillis.toLong(),
                intervalDays = review.interval,
                previousIntervalDays = review.lastInterval,
                kind = review.reviewKind,
            )
        }
        val confirmedIds = collection.reviews.keys
        val pending = store.loadLocalReviewExports().filter { it.reviewId !in confirmedIds }.map { review ->
            CollectionReview(review.noteGuid, review.cardOrdinal, review.reviewId, review.rating, review.durationMillis)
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

    override suspend fun createDeck(name: String) = write { store.createLocalDeck(name, now()); Unit }

    override suspend fun renameDeck(from: String, to: String) = write { store.renameLocalDeck(from, to, now()); Unit }

    override suspend fun saveDeckOptions(deckName: String, options: DeckOptions) =
        write { store.saveDeckOptions(deckName, options, now()); Unit }

    override suspend fun setStudyState(cards: List<SyncCard>, state: CardStudyState) =
        write { store.setCardsStudyState(cards, state, now()); Unit }

    override suspend fun buryCards(cardIds: List<Long>) = write { store.buryCards(cardIds, now()); Unit }

    override suspend fun unburyCards(cardIds: List<Long>) = write { store.unburyCards(cardIds, now()); Unit }

    override suspend fun setFlags(flags: Map<Long, Int>) = write { store.setCardFlags(flags, now()) }

    override suspend fun answer(card: SyncCard, rating: Rating, takenMillis: Long) =
        write { store.recordReview(card, rating, now(), takenMillis); Unit }

    override suspend fun resetCards(cardIds: List<Long>) = write { cardIds.forEach { store.resetCard(it, now()) } }

    override suspend fun setDueDate(cardIds: List<Long>, dueAtMillis: Long) =
        write { cardIds.forEach { store.setCardDueDate(it, dueAtMillis, now()) } }

    override suspend fun deleteDeck(name: String) = write { store.deleteLocalDeck(name, now()); Unit }

    override suspend fun setCardLinks(links: Collection<CardLink>, linked: Boolean): Set<CardLink> = write {
        val before = store.loadLocalContent().cardLinks
        val after = store.setCardLinks(links, linked, now()).cardLinks
        if (linked) after - before else before - after
    }

    override suspend fun saveMedia(filename: String, contentType: String, bytes: ByteArray): SavedMedia = write {
        store.saveMediaAttachment(filename, contentType, bytes, now()).let { SavedMedia(it.filename, it.added) }
    }

    override suspend fun readMedia(filename: String): ByteArray? = withContext(dispatcher) {
        currentSnapshot().collection.media[filename]?.bytes?.takeIf { it.isNotEmpty() }
            ?: store.loadDownloadedMedia(filename)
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

/**
 * The app's one [CollectionAccess], shared by the assistant and plugins: it reads the in-memory app state, and each
 * write publishes fresh local state so every screen (and the next sync) sees it.
 */
internal fun storeCollectionAccess(store: PersistentCollectionStore, state: AppState): CollectionAccess =
    StoreCollectionAccess(
        store = store,
        dispatcher = Dispatchers.Default,
        currentSnapshot = { collectionSnapshot(state) },
        onChanged = { content, reviews ->
            state.localContent.value = content
            state.localReviews.value = reviews
        },
    )

/** The collection as the learner sees it (downloaded plus local changes), with local scheduling state. */
internal fun collectionSnapshot(state: AppState): CollectionSnapshot {
    val local = state.localContent.value
    val reviews = state.localReviews.value
    val collection = state.collection.value.withLocalContent(local)
    val defaults = state.schedulerProfile.value.local.settings.asDeckOptions()
    val deckNames = collection.deckNames + collection.cards.values.map(SyncCard::deckName)
    return CollectionSnapshot(
        collection = collection,
        schedules = reviews.schedules,
        dueDateOverrides = reviews.dueDateOverrides,
        buriedCardIds = reviews.buriedCardIds,
        cardFlags = local.cardFlags,
        deckOptions = deckNames.associateWith { collection.effectiveDeckOptions(it, local.deckOptions, defaults) },
        defaultDeckOptions = defaults,
        nowMillis = currentEpochMillis(),
        cardLinks = local.cardLinks,
        noteChangedAtMillis = local.noteChangedAtMillis,
        studyDayPolicy = state.studyDayPolicy.value,
    )
}
