package tech.kelma.app

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.kelma.app.words.WordData
import tech.kelma.app.words.WordOperation
import tech.kelma.app.words.WordOperationResult
import tech.kelma.app.words.error
import tech.kelma.app.words.wordCards

/**
 * [CollectionAccess] over the app's store. [snapshot] reads the in-memory app state (cheap);
 * every write runs on [dispatcher] and then hands fresh local state to [onChanged] so screens refresh.
 */
internal class StoreCollectionAccess(
    private val store: PersistentCollectionStore,
    private val interchange: CollectionInterchangeService?,
    private val dispatcher: CoroutineDispatcher,
    private val currentSnapshot: () -> CollectionSnapshot,
    private val onChanged: (LocalContentSnapshot, LocalReviewSnapshot) -> Unit,
    private val now: () -> Long = ::currentEpochMillis,
) : CollectionAccess {
    override suspend fun snapshot(): CollectionSnapshot = withContext(dispatcher) { currentSnapshot() }

    override suspend fun search(query: String, offset: Int, limit: Int): CollectionSearchPage =
        withContext(dispatcher) {
            val snapshot = currentSnapshot()
            val waiting = if ("is:waiting" in query.lowercase()) snapshot.waitingCardIds else emptySet()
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

    override suspend fun saveNotetype(notetype: SyncNotetype, fieldMap: NotetypeFieldMap?) =
        write { store.contentEditor.saveNotetype(notetype, now(), fieldMap) }

    override suspend fun deleteNotetype(notetypeId: Long) =
        write { store.contentEditor.deleteNotetype(notetypeId, now()) }

    override suspend fun createDeck(name: String) = write { store.createLocalDeck(name, now()); Unit }

    override suspend fun renameDeck(from: String, to: String) = write { store.renameLocalDeck(from, to, now()); Unit }

    override suspend fun saveDeckOptions(deckName: String, options: DeckOptions) =
        write { store.saveDeckOptions(deckName, options, now()); Unit }

    override suspend fun createPreset(name: String, options: DeckOptions): String =
        write { store.createDeckOptionsPreset(null, name, options, now()).presetNamed(name) }

    override suspend fun clonePreset(sourceId: String, name: String): String =
        write { store.cloneDeckOptionsPreset(null, sourceId, name, now()).presetNamed(name) }

    override suspend fun updatePreset(id: String, options: DeckOptions) =
        write { store.updateDeckOptionsPreset(id, options, now()); Unit }

    override suspend fun renamePreset(id: String, name: String) =
        write { store.renameDeckOptionsPreset(id, name, now()); Unit }

    override suspend fun deletePreset(id: String) = write { store.deleteDeckOptionsPreset(id, now()); Unit }

    override suspend fun assignPreset(deckName: String, presetId: String?) =
        write { store.assignDeckOptionsPreset(deckName, presetId, now()); Unit }

    override suspend fun setStudyState(cards: List<SyncCard>, state: CardStudyState) =
        write { store.setCardsStudyState(cards, state, now()); Unit }

    override suspend fun buryCards(cardIds: List<Long>) = write { store.buryCards(cardIds, now()); Unit }

    override suspend fun unburyCards(cardIds: List<Long>) = write { store.unburyCards(cardIds, now()); Unit }

    override suspend fun setFlags(flags: Map<Long, Int>) = write { store.setCardFlags(flags, now()) }

    override suspend fun answer(card: SyncCard, rating: Rating, takenMillis: Long) =
        write { store.recordReview(card, rating, now(), takenMillis); Unit }

    override suspend fun undoLastAnswer(deckName: String): Boolean =
        write { store.undoLastReview(deckName, now()) != null }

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

    override suspend fun withdrawMedia(filename: String): Boolean {
        val referenced = snapshot().collection.notes.values.any { note -> note.fields.any { filename in it } }
        return !referenced && write { store.withdrawPendingMedia(filename) } != null
    }

    override suspend fun export(options: CollectionExportOptions): CollectionExportFile = withContext(dispatcher) {
        val snapshot = currentSnapshot()
        val local = store.loadLocalContent()
        val reviews = store.loadLocalReviews(now())
        store.exportCollection(interchange(), snapshot.collection, local, reviews, snapshot.defaultDeckOptions, options)
    }

    override suspend fun import(document: InterchangeDocument): CollectionImportResult = write {
        val service = interchange()
        store.importPlanned(service.previewImport(document, service.initialTextKind(document)), now()).report
    }

    private fun interchange(): CollectionInterchangeService =
        checkNotNull(interchange) { "Importing and exporting aren't available here" }

    override suspend fun wordLanguages(): List<String> = withContext(dispatcher) {
        (store.words.cursors().keys + store.words.addedLanguages() + store.words.pending().map { it.language }).distinct().sorted()
    }

    override suspend fun words(language: String): WordData = withContext(dispatcher) {
        val snapshot = currentSnapshot()
        val data = store.words.effective(language)
        data.copy(cards = wordCards(snapshot.collection, snapshot.schedules, data.links.map { it.note }.toSet()))
    }

    override suspend fun wordOperations(operations: List<WordOperation>): List<WordOperationResult> {
        val results = withContext(dispatcher) {
            val accepted = operations.filter { it.error().isEmpty() }
            store.words.record(accepted, now())
            operations.map { op -> op.error().let { error -> WordOperationResult(op.id, applied = error.isEmpty(), error = error) } }
        }
        if (results.any { it.applied }) store.wordsChanged()
        return results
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
internal fun storeCollectionAccess(
    store: PersistentCollectionStore,
    state: AppState,
    interchange: CollectionInterchangeService,
): CollectionAccess =
    StoreCollectionAccess(
        store = store,
        interchange = interchange,
        dispatcher = Dispatchers.Default,
        currentSnapshot = { collectionSnapshot(state) },
        onChanged = { content, reviews ->
            state.localContent.value = content
            state.localReviews.value = reviews
        },
    )

/** The collection as the learner sees it in the app. */
internal fun collectionSnapshot(state: AppState): CollectionSnapshot = collectionSnapshot(
    downloaded = state.collection.value,
    local = state.localContent.value,
    reviews = state.localReviews.value,
    defaults = state.schedulerProfile.value.local.settings.asDeckOptions(),
    studyDayPolicy = state.studyDayPolicy.value,
    nowMillis = currentEpochMillis(),
)

/** The collection as the learner sees it (downloaded plus local changes), with local scheduling state. */
internal fun collectionSnapshot(
    downloaded: SyncedCollection,
    local: LocalContentSnapshot,
    reviews: LocalReviewSnapshot,
    defaults: DeckOptions,
    studyDayPolicy: AccountStudyDayPolicy,
    nowMillis: Long,
): CollectionSnapshot {
    val collection = downloaded.withLocalContent(local)
    val deckNames = collection.deckNames + collection.cards.values.map(SyncCard::deckName)
    return CollectionSnapshot(
        collection = collection,
        schedules = reviews.schedules,
        dueDateOverrides = reviews.dueDateOverrides,
        buriedCardIds = reviews.buriedCardIds,
        buriedNoteGuids = reviews.buriedNoteGuids,
        cardFlags = local.cardFlags,
        deckOptions = deckNames.associateWith { collection.effectiveDeckOptions(it, local.deckOptions, defaults) },
        defaultDeckOptions = defaults,
        nowMillis = nowMillis,
        cardLinks = local.cardLinks,
        noteChangedAtMillis = local.noteChangedAtMillis,
        studyDayPolicy = studyDayPolicy,
        deckPresets = local.deckPresets,
        studiedTodayByDeck = reviews.studiedTodayByDeck,
        studiedCardOrdsByNoteToday = reviews.studiedCardOrdsByNoteToday,
    )
}

/** The id of the preset called [name] (names are unique, ignoring case). */
private fun LocalContentSnapshot.presetNamed(name: String): String =
    deckPresets.presets.first { it.name.equals(name.trim(), ignoreCase = true) }.id
