package tech.kelma.app

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.kelma.db.KelmaDatabase

internal class BrowseIndexPersistence(
    private val database: KelmaDatabase,
) {
    private val queries = database.kelmaQueries
    private val mutex = Mutex()
    private var cachedQueryKey: IndexedBrowseQueryKey? = null
    private var cachedQuery: IndexedBrowsePage? = null

    /** What the search sees of each card, built with the index (they change together). */
    private var searchContents: Map<Long, BrowseSearchContent>? = null

    suspend fun prepare(collection: SyncedCollection) = mutex.withLock {
        if (queries.selectBrowseIndexDirty().executeAsOne() != 0L) rebuild(collection)
    }

    suspend fun loadPage(
        collection: SyncedCollection,
        request: BrowsePageRequest,
        rebuildIfDirty: Boolean = true,
    ): BrowsePage = mutex.withLock {
        require(request.offset >= 0) { "Browse page offset cannot be negative" }
        require(request.limit in 1..500) { "Browse page size must be between 1 and 500" }
        if (rebuildIfDirty && queries.selectBrowseIndexDirty().executeAsOne() != 0L) {
            rebuild(collection)
        }
        val key = IndexedBrowseQueryKey(
            request.queryId,
            request.query,
            request.sorting,
            if (request.query.contains("is:due", ignoreCase = true)) request.nowMillis / 30_000L else 0L,
            request.waitingCardIds,
        )
        val indexed = cachedQuery.takeIf { cachedQueryKey == key } ?: database.transactionWithResult {
            // SQL knows each card's state, due time and place in the sort; the search decides which cards are found.
            val contents = searchContents ?: collection.searchContents().also { searchContents = it }
            val flags = queries.selectLocalCardFlags { cardId, flag -> cardId to flag.toInt() }.executeAsList().toMap()
            val rows = queries.selectBrowseResultRows(
                sortField = request.sorting.field.name,
                ascending = if (request.sorting.ascending) 1 else 0,
            ) { cardId, state, dueMillis ->
                IndexedBrowseRow(cardId, BrowseCardState.valueOf(state), dueMillis)
            }.executeAsList().searchedBy(parseBrowseSearch(request.query), request.nowMillis, { contents[it.cardId] }) {
                BrowseSearchState(
                    state = it.state,
                    dueMillis = it.dueMillis,
                    flag = flags[it.cardId] ?: collection.cards[it.cardId]?.flag?.flag ?: 0,
                    waiting = it.cardId in request.waitingCardIds,
                )
            }
            val decks = queries.selectBrowseDeckFacets { deck, count -> deck to count.toInt() }.executeAsList()
            val tags = queries.selectBrowseTagFacets { tag, count -> tag to count.toInt() }.executeAsList()
            IndexedBrowsePage(rows, rows.size, decks, tags)
        }.also {
            cachedQueryKey = key
            cachedQuery = it
        }
        val pageStart = request.offset.coerceIn(0, indexed.rows.size)
        val pageEnd = (pageStart.toLong() + request.limit)
            .coerceAtMost(indexed.rows.size.toLong())
            .toInt()
        val renderedRows = indexed.rows.subList(pageStart, pageEnd).mapNotNull { indexedRow ->
            collection.cards[indexedRow.cardId]?.let(collection::browseContentRow)?.copy(
                state = indexedRow.state,
                dueMillis = indexedRow.dueMillis,
            )
        }
        BrowsePage(
            renderedRows,
            indexed.totalCount,
            indexed.decks.takeIf { request.offset == 0 }.orEmpty(),
            indexed.tags.takeIf { request.offset == 0 }.orEmpty(),
        )
    }

    private suspend fun rebuild(collection: SyncedCollection) {
        cachedQueryKey = null
        cachedQuery = null
        searchContents = null
        val coroutineContext = currentCoroutineContext()
        database.transaction {
            queries.clearBrowseQueryTerms()
            queries.clearBrowseIndexTags()
            queries.clearBrowseIndexCards()
            collection.cards.values.forEachIndexed { index, card ->
                if (index % 128 == 0) coroutineContext.ensureActive()
                collection.browseIndexEntry(card)?.let(::insert)
            }
            queries.markBrowseIndexClean()
        }
    }

    private fun insert(entry: BrowseIndexEntry) {
        queries.insertBrowseIndexCard(
            entry.row.cardId,
            entry.row.noteGuid,
            entry.cardOrd.toLong(),
            entry.questionSort,
            entry.answerSort,
            entry.row.deck,
            entry.deckSort,
            entry.notetypeSort,
            entry.tagsSort,
            entry.searchText,
            if (entry.row.state == BrowseCardState.Suspended) "suspended" else "active",
            if (entry.row.isLocal) 1 else 0,
            entry.remoteDueAtMillis,
            entry.remoteDueModifiedAtMillis,
            entry.row.createdAtMillis,
        )
        entry.row.tags.distinctBy(String::lowercase).forEach { tag ->
            queries.insertBrowseIndexTag(entry.row.cardId, tag, tag.lowercase())
        }
    }
}

private data class IndexedBrowseQueryKey(
    val queryId: String,
    val query: String,
    val sorting: BrowseSorting,
    val timeKey: Long,
    val waitingCardIds: Set<Long>,
)

private data class IndexedBrowseRow(
    val cardId: Long,
    val state: BrowseCardState,
    val dueMillis: Long?,
)

private data class IndexedBrowsePage(
    val rows: List<IndexedBrowseRow>,
    val totalCount: Int,
    val decks: List<Pair<String, Int>>,
    val tags: List<Pair<String, Int>>,
)

private data class BrowseIndexEntry(
    val row: BrowseCardRow,
    val cardOrd: Int,
    val questionSort: String,
    val answerSort: String,
    val deckSort: String,
    val notetypeSort: String,
    val tagsSort: String,
    val searchText: String,
    val remoteDueAtMillis: Long,
    val remoteDueModifiedAtMillis: Long,
)

private fun SyncedCollection.browseIndexEntry(card: SyncCard): BrowseIndexEntry? {
    val note = notes[card.noteGuid] ?: return null
    val notetype = notetypes[note.notetypeId]?.name ?: "Basic"
    val fields = note.fields.map(String::asPlainCardText)
    val question = fields.firstOrNull().orEmpty().ifBlank { "(empty card)" }
    val answer = fields.getOrNull(1).orEmpty().ifBlank { "(no answer content)" }
    val questionSort = question.lowercase()
    val answerSort = answer.lowercase()
    val deckSort = card.deckName.lowercase()
    val notetypeSort = notetype.lowercase()
    val tagsSort = note.tags.joinToString(",").lowercase()
    val searchText = fields.map(String::lowercase)
        .plus(deckSort)
        .plus(notetypeSort)
        .plus(note.tags.map(String::lowercase))
        .joinToString("\u001F")
    val row = BrowseCardRow(
        cardId = card.cardId,
        noteGuid = note.guid,
        question = question,
        answer = answer,
        deck = card.deckName,
        notetype = notetype,
        tags = note.tags,
        state = if (card.studyState == CardStudyState.Suspended) {
            BrowseCardState.Suspended
        } else {
            BrowseCardState.New
        },
        dueMillis = null,
        isLocal = card.cardId < 0,
        createdAtMillis = card.createdAtMillis(),
    )
    return BrowseIndexEntry(
        row = row,
        cardOrd = card.ord,
        questionSort = questionSort,
        answerSort = answerSort,
        deckSort = deckSort,
        notetypeSort = notetypeSort,
        tagsSort = tagsSort,
        searchText = searchText,
        remoteDueAtMillis = card.dueDateOverrideMillis,
        remoteDueModifiedAtMillis = rfc3339ToEpochMillis(card.dueDateOverrideClientModifiedAt) ?: 0L,
    )
}
