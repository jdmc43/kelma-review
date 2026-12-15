package tech.kelma.app.words

import tech.kelma.app.CardStudyState
import tech.kelma.app.LocalCardSchedule
import tech.kelma.app.ReviewPhase
import tech.kelma.app.SyncedCollection

private val Tag = Regex("<[^>]*>")
private val Sound = Regex("\\[sound:[^]]*]")
private val Space = Regex("\\s+")
private val Entities = mapOf("&nbsp;" to " ", "&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'")

/** A note field as plain text on one line (no markup, sounds or entities). */
internal fun noteFieldText(html: String): String {
    var text = html.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ").replace(Sound, " ").replace(Tag, "")
    Entities.forEach { (entity, char) -> text = text.replace(entity, char) }
    return text.replace(Space, " ").trim()
}

private fun ReviewPhase?.wordPhase(): String = when (this) {
    null -> "new"
    ReviewPhase.Learning -> "learning"
    ReviewPhase.Review -> "review"
    ReviewPhase.Relearning -> "relearning"
}

/**
 * This device's cards of the given notes, as the word rules read cards: their schedule from this device's
 * projection (a review counts at once, offline), suspended from their study state.
 */
internal fun wordCards(collection: SyncedCollection, schedules: Map<Long, LocalCardSchedule>, notes: Set<String>): List<WordCard> =
    if (notes.isEmpty()) emptyList() else collection.cards.values.filter { it.noteGuid in notes }.map { card ->
        val schedule = schedules[card.cardId]
        WordCard(
            note = card.noteGuid,
            card = card.cardId,
            ord = card.ord,
            phase = schedule?.phase.wordPhase(),
            scheduledDays = schedule?.scheduledDays?.toLong() ?: 0,
            suspended = card.studyState != CardStudyState.Active,
            lastReview = schedule?.lastReviewAtMillis ?: 0,
        )
    }

/** Notes as the Words view shows them: their first two fields as text, deck, and cards with their stage and due time. */
internal fun collectionNotes(collection: SyncedCollection, schedules: Map<Long, LocalCardSchedule>): NoteLookup {
    val cardsByNote = collection.cards.values.groupBy { it.noteGuid }
    return NoteLookup { guid ->
        val note = collection.notes[guid] ?: return@NoteLookup null
        val cards = cardsByNote[guid].orEmpty().sortedBy { it.ord }
        val text = Triple(
            noteFieldText(note.fields.getOrNull(0).orEmpty()),
            noteFieldText(note.fields.getOrNull(1).orEmpty()),
            cards.firstOrNull()?.deckName.orEmpty(),
        )
        text to cards.map { card ->
            val schedule = schedules[card.cardId]
            WordNoteCard(
                ord = card.ord,
                stage = cardStage(schedule?.phase.wordPhase(), schedule?.scheduledDays?.toLong() ?: 0),
                suspended = card.studyState != CardStudyState.Active,
                dueAtMillis = schedule?.dueAtMillis,
            )
        }
    }
}

/** A note Link a card offers: its guid, first two fields as text, and deck. */
internal data class NoteHit(val guid: String, val front: String, val back: String, val deck: String)

/**
 * Notes whose fields contain any of [texts] (the word and its forms; case-insensitive, on whole text), those
 * containing the first text first; at most [limit].
 */
internal fun searchNotes(collection: SyncedCollection, texts: List<String>, limit: Int = 30): List<NoteHit> {
    // (Arabic script compared without its optional marks: a vowelled card matches a plain spelling.)
    val needles = texts.map { stripArabicMarks(it).trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
    if (needles.isEmpty()) return emptyList()
    val decks = collection.cards.values.groupBy { it.noteGuid }.mapValues { (_, cards) -> cards.minByOrNull { it.ord }?.deckName.orEmpty() }
    return collection.notes.values.asSequence().mapNotNull { note ->
        val fields = note.fields.map(::noteFieldText)
        val text = stripArabicMarks(fields.joinToString("\u0000")).lowercase()
        val best = needles.indexOfFirst { text.contains(it) }
        if (best < 0) null else best to NoteHit(note.guid, fields.getOrNull(0).orEmpty(), fields.getOrNull(1).orEmpty(), decks[note.guid].orEmpty())
    }.sortedBy { it.first }.take(limit).map { it.second }.toList()
}
