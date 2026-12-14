package tech.kelma.app.words

/** Why a lemma has its state: the learner's mark, or the cards of its linked notes. */
internal enum class StateSource { Mark, Cards }

internal data class LemmaState(
    val state: WordStage,
    val from: StateSource,
    val cards: Int,
    val lastReview: Long?,
    val notes: List<String>,
)

/**
 * A learner's lemma states from their data (@kelma/words' lemmaStates):
 * 1. ignored when they ignored it (always);
 * 2. else their mark when it is newer than the last review of its cards, or when it has no card that counts;
 * 3. else the furthest stage among the cards of its linked notes (suspended cards don't count);
 * 4. else none: not the learner's word (absent).
 */
internal fun lemmaStates(marks: List<WordMark>, links: List<WordLink>, cards: List<WordCard>): Map<String, LemmaState> {
    val cardsByNote = cards.groupBy { it.note }
    val notesByLemma = LinkedHashMap<String, MutableList<String>>()
    links.forEach { link ->
        val notes = notesByLemma.getOrPut(link.lemma) { mutableListOf() }
        if (link.note !in notes) notes += link.note
    }
    val markByLemma = LinkedHashMap<String, WordMark>()
    marks.forEach { mark ->
        val had = markByLemma[mark.lemma]
        if (had == null || mark.at >= had.at) markByLemma[mark.lemma] = mark
    }
    val out = LinkedHashMap<String, LemmaState>()
    for (lemma in (notesByLemma.keys + markByLemma.keys)) {
        val notes = notesByLemma[lemma].orEmpty()
        var stage: WordStage? = null
        var counted = 0
        var lastReview: Long? = null
        notes.forEach { note ->
            cardsByNote[note].orEmpty().filterNot { it.suspended }.forEach { card ->
                counted++
                stage = furtherStage(stage, cardStage(card.phase, card.scheduledDays))
                if (card.lastReview > 0 && (lastReview == null || card.lastReview > (lastReview ?: 0))) lastReview = card.lastReview
            }
        }
        val mark = markByLemma[lemma]
        val markWins = mark != null && (mark.state == WordStage.Ignored.id || counted == 0 || mark.at > (lastReview ?: 0))
        val state = if (markWins) WordStage.of(mark?.state) else stage
        if (state != null) out[lemma] = LemmaState(state, if (markWins) StateSource.Mark else StateSource.Cards, counted, lastReview, notes)
    }
    return out
}

internal fun lemmaStates(data: WordData): Map<String, LemmaState> = lemmaStates(data.marks, data.links, data.cards)
