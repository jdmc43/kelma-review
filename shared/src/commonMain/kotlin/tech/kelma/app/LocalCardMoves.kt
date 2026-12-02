package tech.kelma.app

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import tech.kelma.db.KelmaDatabase

/** A downloaded card's pending move to another deck, keyed by portable card identity. */
data class LocalCardMove(
    val noteGuid: String,
    val cardOrd: Int,
    val cardId: Long,
    val deckName: String,
    val clientModifiedAtMillis: Long,
    val uploadState: String,
)

data class PendingCardMoveUpload(
    val key: String,
    val cardId: Long,
    val clientModifiedAtMillis: Long,
    val body: CardPushBody,
    /** A deck record to create first when the target deck is not on KelmaSync yet. */
    val deck: Pair<String, DeckPushBody>?,
)

/**
 * Moves individual cards between decks. Downloaded cards get a synchronized overlay row (uploaded as a
 * content-only card write that keeps the source scheduling payload); locally authored cards change in
 * place and re-enter the note outbox.
 */
internal class LocalCardMovePersistence(private val database: KelmaDatabase) {
    private val queries = database.kelmaQueries
    private val moves = database.kelmaQueries

    fun move(cards: List<SyncCard>, requestedDeck: String, raw: SyncedCollection, nowMillis: Long) {
        val deckName = normalizeDeckName(requestedDeck)
        val rawByKey = raw.cards.values.associateBy { cardStudyKey(it.noteGuid, it.ord) }
        database.transaction {
            deckHierarchyNames(deckName).forEach { queries.insertLocalDeck(it, nowMillis) }
            cards.distinctBy { cardStudyKey(it.noteGuid, it.ord) }.forEach { card ->
                val downloaded = rawByKey[cardStudyKey(card.noteGuid, card.ord)]
                when {
                    downloaded == null -> {
                        moves.updateLocalCardDeckById(deckName = deckName, cardId = card.cardId)
                        queries.upsertLocalNoteSync(card.noteGuid, "upsert", "", nowMillis)
                    }
                    downloaded.deckName == deckName ->
                        moves.deleteLocalCardMove(card.noteGuid, card.ord.toLong())
                    else -> moves.upsertLocalCardMove(
                        noteGuid = card.noteGuid,
                        cardOrd = card.ord.toLong(),
                        cardId = downloaded.cardId,
                        deckName = deckName,
                        clientModifiedAt = nowMillis,
                    )
                }
            }
            queries.markBrowseIndexDirty()
        }
    }

    fun load(): List<LocalCardMove> = moves.selectLocalCardMoves { noteGuid, ord, cardId, deck, modified, state ->
        LocalCardMove(noteGuid, ord.toInt(), cardId, deck, modified, state)
    }.executeAsList()

    fun pendingUploads(raw: SyncedCollection, displayed: SyncedCollection, local: LocalContentSnapshot) =
        load().filter { it.uploadState == "pending" }.mapNotNull { move ->
            val key = cardStudyKey(move.noteGuid, move.cardOrd)
            val card = raw.cards.values.firstOrNull { cardStudyKey(it.noteGuid, it.ord) == key }
                ?: return@mapNotNull null
            val modifiedAt = epochMillisToRfc3339(move.clientModifiedAtMillis)
            val deck = move.deckName.takeIf { name -> raw.deckRecords.keys.none { it.equals(name, ignoreCase = true) } }
                ?.let { name -> name to DeckPushBody(newDeckConfig(displayed, name, local), modifiedAt, "") }
            PendingCardMoveUpload(
                key = key,
                cardId = card.cardId,
                clientModifiedAtMillis = move.clientModifiedAtMillis,
                body = CardPushBody(
                    noteGuid = card.noteGuid,
                    deckName = move.deckName,
                    ord = card.ord,
                    scheduling = card.scheduling,
                    clientModifiedAt = modifiedAt,
                    createdAt = card.creationTimestamp(),
                ),
                deck = deck,
            )
        }

    fun markUploaded(uploads: Collection<PendingCardMoveUpload>) {
        database.transaction {
            uploads.forEach { upload ->
                val (noteGuid, ord) = upload.key.splitCardStudyKey()
                moves.markLocalCardMoveUploaded(noteGuid, ord.toLong(), upload.clientModifiedAtMillis)
            }
        }
    }

    /**
     * After a pull: drop moves KelmaSync shows (or whose card is gone) and retry uploaded moves it does
     * not show yet, as card study states do. Remote write times cannot order moves, because the server
     * projection restamps a card whenever it reschedules it.
     */
    fun reconcile(downloaded: SyncedCollection) {
        val remoteByKey = downloaded.cards.values.associateBy { cardStudyKey(it.noteGuid, it.ord) }
        load().forEach { move ->
            val remote = remoteByKey[cardStudyKey(move.noteGuid, move.cardOrd)]
            when {
                remote == null || remote.deckName == move.deckName ->
                    moves.deleteLocalCardMove(move.noteGuid, move.cardOrd.toLong())
                move.uploadState == "uploaded" -> moves.retryLocalCardMove(move.noteGuid, move.cardOrd.toLong())
            }
        }
    }

    private fun newDeckConfig(displayed: SyncedCollection, name: String, local: LocalContentSnapshot) =
        buildJsonObject {
            displayed.deckRecords[name]?.config?.forEach { (key, value) -> put(key, value) }
            local.deckOptions[name]?.let { options ->
                put("newLimit", JsonPrimitive(options.newCardsPerDay))
                put("reviewLimit", JsonPrimitive(options.maximumReviewsPerDay))
            }
        }
}

/** Shows each pending move in the displayed collection. */
internal fun Map<Long, SyncCard>.withCardMoves(moves: Map<String, String>): Map<Long, SyncCard> =
    if (moves.isEmpty()) this else mapValues { (_, card) ->
        moves[cardStudyKey(card.noteGuid, card.ord)]?.let { card.copy(deckName = it) } ?: card
    }
