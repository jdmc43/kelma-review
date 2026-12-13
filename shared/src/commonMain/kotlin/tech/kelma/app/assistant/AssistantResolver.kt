package tech.kelma.app.assistant

import tech.kelma.app.CollectionSnapshot
import tech.kelma.app.CollectionAccess
import kotlinx.serialization.json.JsonObject
import tech.kelma.app.CardStudyState
import tech.kelma.app.ReviewPhase
import tech.kelma.app.SyncCard
import tech.kelma.app.SyncNote
import tech.kelma.app.SyncNotetype
import tech.kelma.app.asPlainCardText
import tech.kelma.app.fieldNames
import tech.kelma.app.formatDueDate
import tech.kelma.app.normalizeDeckName
import tech.kelma.app.templatePosition

internal const val MaxSelectedCards = 5_000
private const val MaxScannedCards = 20_000
private const val SearchPageSize = 500

/** Resolves names and ids from tool arguments against one snapshot, with errors the model can act on. */
internal class AssistantResolver(
    val snapshot: CollectionSnapshot,
    private val collection: CollectionAccess,
) {
    /** Card prerequisites of the snapshot, for reads (what a card needs, unlocks and waits for). */
    val cardPrerequisites by lazy { prerequisites() }

    private val cardsByNote: Map<String, List<SyncCard>> by lazy {
        snapshot.collection.cards.values.groupBy(SyncCard::noteGuid).mapValues { (_, cards) -> cards.sortedBy { it.ord } }
    }

    fun notetype(reference: String): SyncNotetype {
        val types = snapshot.collection.notetypes.values
        return types.firstOrNull { it.notetypeId.toString() == reference.trim() }
            ?: types.firstOrNull { it.name.equals(reference.trim(), ignoreCase = true) }
            ?: toolError("No note type \"$reference\". Note types: ${types.joinToString { it.name }.take(600)}")
    }

    fun fieldNames(notetype: SyncNotetype): List<String> = notetype.definition.fieldNames(0)

    fun note(noteId: String): SyncNote =
        snapshot.collection.notes[noteId] ?: toolError("No note with id $noteId (ids come from tool results)")

    fun cardsOf(noteGuid: String): List<SyncCard> = cardsByNote[noteGuid].orEmpty()

    /** The existing deck spelled as in the collection, or the normalized new name. */
    fun deckName(reference: String, mustExist: Boolean): String {
        val normalized = runCatching { normalizeDeckName(reference) }.getOrElse { toolError(it.message ?: "Bad deck name") }
        val existing = allDeckNames().firstOrNull { it.equals(normalized, ignoreCase = true) }
        if (mustExist && existing == null) toolError("No deck \"$reference\". Decks: ${allDeckNames().take(60).joinToString()}")
        return existing ?: normalized
    }

    fun allDeckNames(): List<String> = (snapshot.collection.deckNames + snapshot.collection.cards.values.map { it.deckName })
        .distinctBy(String::lowercase).sortedWith(String.CASE_INSENSITIVE_ORDER)

    fun stateOf(card: SyncCard): String {
        if (card.studyState == CardStudyState.Suspended) return "suspended"
        return when (snapshot.schedules[card.cardId]?.phase) {
            ReviewPhase.Learning, ReviewPhase.Relearning -> "learning"
            ReviewPhase.Review -> "review"
            else -> "new"
        }
    }

    fun dueDate(card: SyncCard): String? {
        val due = snapshot.dueDateOverrides[card.cardId] ?: snapshot.schedules[card.cardId]?.dueAtMillis ?: return null
        return formatDueDate(due)
    }

    fun templateName(notetype: SyncNotetype?, ord: Int): String =
        notetype?.templateNames()?.getOrNull(notetype.definition.templatePosition(ord)) ?: "Card ${ord + 1}"

    /** Cards chosen by a selector object: exactly one of note_ids, card_ids or query (+ field filter). */
    suspend fun selectCards(selector: JsonObject): List<SyncCard> {
        val noteIds = selector.stringList("note_ids", MaxSelectedCards)
        val cardIds = selector.stringList("card_ids", MaxSelectedCards)
        val query = selector.optString("query")
        val given = listOf(noteIds.isNotEmpty(), cardIds.isNotEmpty(), query != null).count { it }
        if (given != 1) toolError("Give exactly one of note_ids, card_ids or query")
        val cards = when {
            noteIds.isNotEmpty() -> noteIds.flatMap { id -> note(id).let { cardsOf(it.guid) } }
            cardIds.isNotEmpty() -> cardIds.map { id ->
                id.toLongOrNull()?.let(snapshot.collection.cards::get) ?: toolError("No card with id $id")
            }
            else -> queryCards(query.orEmpty())
        }
        val filtered = filterByField(cards, selector.optString("field"), selector.optString("pattern"))
        if (filtered.isEmpty()) toolError("The selection matches no cards")
        if (filtered.size > MaxSelectedCards) toolError("The selection has ${filtered.size} cards; at most $MaxSelectedCards")
        return filtered.distinctBy(SyncCard::cardId)
    }

    /** How many cards a query matches. */
    suspend fun countCards(query: String): Int = collection.search(query, 0, 1).totalCards

    /** Every card a query matches, in search order, refusing unbounded scans. */
    suspend fun queryCards(query: String): List<SyncCard> {
        val first = collection.search(query, 0, SearchPageSize)
        if (first.totalCards > MaxScannedCards) {
            toolError("\"$query\" matches ${first.totalCards} cards; narrow it (deck:, tag:, note:, is:)")
        }
        val rows = first.rows.toMutableList()
        while (rows.size < first.totalCards) {
            val page = collection.search(query, rows.size, SearchPageSize)
            if (page.rows.isEmpty()) break
            rows += page.rows
        }
        return rows.mapNotNull { snapshot.collection.cards[it.cardId] }
    }

    fun filterByField(cards: List<SyncCard>, field: String?, pattern: String?): List<SyncCard> {
        if (field == null && pattern == null) return cards
        if (field == null || pattern == null) toolError("`field` and `pattern` go together")
        if (pattern.length > 200) toolError("`pattern` is too long")
        val regex = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }
            .getOrElse { toolError("`pattern` is not a valid regular expression") }
        return cards.filter { card ->
            val note = snapshot.collection.notes[card.noteGuid] ?: return@filter false
            val notetype = snapshot.collection.notetypes[note.notetypeId]
            val index = notetype?.definition?.fieldNames(note.fields.size)
                ?.indexOfFirst { it.equals(field, ignoreCase = true) } ?: -1
            index >= 0 && regex.containsMatchIn(note.fields.getOrElse(index) { "" }.asPlainCardText())
        }
    }
}

internal fun SyncNotetype.templateNames(): List<String> =
    (definition["tmpls"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapIndexed { index, element ->
        ((element as? JsonObject)?.get("name") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "Card ${index + 1}"
    }

internal fun String.truncated(limit: Int): String = if (length <= limit) this else take(limit - 1) + "…"
