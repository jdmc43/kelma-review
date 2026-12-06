package tech.kelma.app

import kotlin.math.ceil

/** The time per answer the estimate uses: the last 30 days, each answer counted up to a minute. */
internal const val StudyPaceWindowMillis = 30L * 24 * 60 * 60 * 1_000
private const val StudyPaceAnswerCapMillis = 60_000L
private const val StudyPaceMinimumAnswers = 5

/**
 * The learner's recent answers for the time estimate: how many and how long, each counted up to a minute. A new
 * answer adds to it as it is saved; loading the reviews recounts the last 30 days.
 */
data class StudyPace(val answers: Int = 0, val millis: Long = 0) {
    /** The typical time per answer; null with too few answers to tell. */
    val millisPerAnswer: Long? get() = if (answers < StudyPaceMinimumAnswers) null else millis / answers

    operator fun plus(answerMillis: Long): StudyPace =
        if (answerMillis <= 0) this else StudyPace(answers + 1, millis + answerMillis.coerceAtMost(StudyPaceAnswerCapMillis))

    companion object {
        fun of(answerMillis: List<Long>): StudyPace = answerMillis.fold(StudyPace(), StudyPace::plus)
    }
}

/** Cards left to study today: the top-level decks' counts (a parent deck's counts include its subdecks). */
internal fun remainingStudyCards(decks: List<DeckSummary>): Int =
    deckListRows(decks, emptySet()).filter { it.depth == 0 }
        .sumOf { it.deck.newCount + it.deck.learningCount + it.deck.dueCount }

/**
 * The deck list's next step: "Study 46 cards · about 8 min" before studying, then what was studied today and
 * what is left. The estimate uses the learner's own pace ([StudyPace]); without one there is no estimate.
 */
internal fun deckListSummary(remainingCards: Int, studiedCards: Int, studiedMillis: Long, paceMillis: Long?): String {
    val minutes = paceMillis?.takeIf { remainingCards > 0 }
        ?.let { ceil(remainingCards * it / 60_000.0).toLong().coerceAtLeast(1) }
    val studied = studiedTodaySummary(studiedCards, studiedMillis)
    val left = when {
        remainingCards <= 0 -> null
        studied == null -> "Study $remainingCards ${if (remainingCards == 1) "card" else "cards"}" +
            (minutes?.let { " · about $it min" } ?: "")
        else -> "$remainingCards left" + (minutes?.let { ", about $it min" } ?: "")
    }
    return listOfNotNull(studied, left).joinToString(" · ").ifEmpty { "All caught up for today" }
}
