package tech.kelma.app.words

import kotlinx.serialization.Serializable

// A learner's word data, as KelmaSync's /v2/words/data returns it (and Kelma Review keeps its synced copy):
// marks, links, form corrections, their own lemmas, meanings, and the cards of linked notes.

@Serializable
internal data class WordMark(val lemma: String, val state: String, val at: Long, val deleted: Boolean = false)

@Serializable
internal data class WordLink(val lemma: String, val note: String, val how: String = "", val at: Long = 0, val deleted: Boolean = false)

@Serializable
internal data class WordFormCorrection(val form: String, val lemma: String, val action: String, val deleted: Boolean = false)

@Serializable
internal data class UserLemma(
    val lemma: String,
    val headword: String,
    val pos: String = "",
    val forms: List<String> = emptyList(),
    val deleted: Boolean = false,
)

@Serializable
internal data class WordMeaning(val lemma: String, val meaning: String, val source: String = "you", val deleted: Boolean = false)

/** A card of a linked note: its schedule (phase, days between reviews), whether suspended, its last review (ms). */
@Serializable
internal data class WordCard(
    val note: String,
    val card: Long = 0,
    val ord: Int = 0,
    val phase: String = "new",
    val scheduledDays: Long = 0,
    val suspended: Boolean = false,
    val lastReview: Long = 0,
)

internal data class WordData(
    val marks: List<WordMark> = emptyList(),
    val links: List<WordLink> = emptyList(),
    val forms: List<WordFormCorrection> = emptyList(),
    val userLemmas: List<UserLemma> = emptyList(),
    val meanings: List<WordMeaning> = emptyList(),
    val cards: List<WordCard> = emptyList(),
)

/** KelmaSync's answer to /v2/words/data (and its changes: removed rows carry deleted; deleted notes). */
@Serializable
internal data class WordDataResponse(
    val serverTime: String = "",
    val language: String = "",
    val marks: List<WordMark> = emptyList(),
    val links: List<WordLink> = emptyList(),
    val forms: List<WordFormCorrection> = emptyList(),
    val userLemmas: List<UserLemma> = emptyList(),
    val meanings: List<WordMeaning> = emptyList(),
    val cards: List<WordCard> = emptyList(),
    val removedNotes: List<String> = emptyList(),
)

/** Data after changes (mergeWordData): changed rows replace theirs, removed ones go, and a deleted note's links. */
internal fun WordData.merged(changes: WordDataResponse): WordData {
    val removed = changes.removedNotes.toSet()
    fun <T> merge(rows: List<T>, changed: List<T>, key: (T) -> String, deleted: (T) -> Boolean): List<T> {
        val byKey = LinkedHashMap<String, T>()
        rows.forEach { byKey[key(it)] = it }
        changed.forEach { if (deleted(it)) byKey.remove(key(it)) else byKey[key(it)] = it }
        return byKey.values.toList()
    }
    return WordData(
        marks = merge(marks, changes.marks, { it.lemma }, { it.deleted }),
        links = merge(links, changes.links, { "${it.lemma}\u0000${it.note}" }, { it.deleted }).filter { it.note !in removed },
        forms = merge(forms, changes.forms, { "${it.form}\u0000${it.lemma}" }, { it.deleted }),
        userLemmas = merge(userLemmas, changes.userLemmas, { it.lemma }, { it.deleted }),
        meanings = merge(meanings, changes.meanings, { it.lemma }, { it.deleted }),
        cards = merge(cards, changes.cards, { it.card.toString() }, { false }).filter { it.note !in removed },
    )
}
