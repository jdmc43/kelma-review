package tech.kelma.app.assistant

import tech.kelma.app.CollectionReview
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import tech.kelma.app.CardTemplateRenderer
import tech.kelma.app.Rating
import tech.kelma.app.SyncCard
import tech.kelma.app.cardStudyKey
import kotlin.math.roundToInt

private const val MillisPerDay = 86_400_000L
private const val HardestCards = 15

/**
 * Leech analysis from immutable review history plus local FSRS state: again-rate in a window, the cards
 * with the most lapses, their recent answers, and siblings sharing an answer (a common interference cause).
 */
internal suspend fun AssistantResolver.reviewStats(arguments: JsonObject, reviews: List<CollectionReview>): JsonObject {
    val days = arguments.optInt("days", 1..3_650) ?: 30
    val threshold = arguments.optInt("leech_threshold", 1..100) ?: 8
    val noteIds = arguments.stringList("note_ids", 200)
    val query = arguments.optString("query")
    val cards: List<SyncCard> = when {
        noteIds.isNotEmpty() -> noteIds.flatMap { cardsOf(note(it).guid) }
        query != null -> queryCards(query)
        else -> snapshot.collection.cards.values.toList()
    }
    val keys = cards.associateBy { cardStudyKey(it.noteGuid, it.ord) }
    val byCard = reviews.filter { cardStudyKey(it.noteGuid, it.cardOrd) in keys }
        .groupBy { cardStudyKey(it.noteGuid, it.cardOrd) }
        .mapValues { (_, list) -> list.sortedBy(CollectionReview::reviewedAtMillis) }
    val since = snapshot.nowMillis - days * MillisPerDay
    val recent = byCard.values.flatten().filter { it.reviewedAtMillis >= since }
    val lapsesOf = { card: SyncCard -> snapshot.schedules[card.cardId]?.lapses ?: 0 }
    val hardest = cards.filter { lapsesOf(it) > 0 || byCard[cardStudyKey(it.noteGuid, it.ord)].orEmpty().any { r -> r.rating == Rating.Again } }
        .sortedWith(
            compareByDescending<SyncCard>(lapsesOf).thenByDescending { card ->
                byCard[cardStudyKey(card.noteGuid, card.ord)].orEmpty().count { it.rating == Rating.Again && it.reviewedAtMillis >= since }
            },
        ).take(HardestCards)
    val answers = answerIndex()
    return buildJsonObject {
        put("cards", cards.size)
        put("days", days)
        put("reviews_in_window", recent.size)
        if (recent.isNotEmpty()) {
            put("again_rate_percent", (recent.count { it.rating == Rating.Again } * 1000.0 / recent.size).roundToInt() / 10.0)
        }
        put("leeches", cards.count { lapsesOf(it) >= threshold })
        put("leech_threshold", threshold)
        putJsonArray("hardest_cards") {
            hardest.forEach { card ->
                val history = byCard[cardStudyKey(card.noteGuid, card.ord)].orEmpty()
                addJsonObject {
                    put("card_id", card.cardId.toString())
                    put("note_id", card.noteGuid)
                    put("deck", card.deckName)
                    put("front", renderedFront(card).truncated(140))
                    put("lapses", lapsesOf(card))
                    put("reviews", history.size)
                    put("again_in_window", history.count { it.rating == Rating.Again && it.reviewedAtMillis >= since })
                    putJsonArray("last_answers") { history.takeLast(8).forEach { add(it.rating.name.lowercase()) } }
                    snapshot.schedules[card.cardId]?.let { schedule ->
                        put("difficulty", (schedule.difficulty * 10).roundToInt() / 10.0)
                        put("stability_days", (schedule.stability * 10).roundToInt() / 10.0)
                        put("interval_days", schedule.scheduledDays)
                    }
                    similarAnswers(card, answers).takeIf { it > 0 }?.let { put("other_cards_with_same_back", it) }
                }
            }
        }
    }
}

private fun AssistantResolver.renderedFront(card: SyncCard): String {
    val note = snapshot.collection.notes[card.noteGuid] ?: return ""
    return CardTemplateRenderer.render(card, note, snapshot.collection.notetypes[note.notetypeId], emptyMap()).front
}

/** Notes grouped by the plain text of their second field (usually the answer). */
private fun AssistantResolver.answerIndex(): Map<String, List<String>> =
    snapshot.collection.notes.values.groupBy({ note -> note.fields.getOrNull(1)?.let(::normalizedAnswer).orEmpty() }, { it.guid })

private fun AssistantResolver.similarAnswers(card: SyncCard, index: Map<String, List<String>>): Int {
    val note = snapshot.collection.notes[card.noteGuid] ?: return 0
    val answer = note.fields.getOrNull(1)?.let(::normalizedAnswer)?.takeIf(String::isNotEmpty) ?: return 0
    return index[answer].orEmpty().count { it != note.guid }
}

private val HtmlTag = Regex("<[^>]+>")
private val Whitespace = Regex("\\s+")

private fun normalizedAnswer(html: String): String = html.replace(HtmlTag, " ").replace(Whitespace, " ").trim().lowercase()
