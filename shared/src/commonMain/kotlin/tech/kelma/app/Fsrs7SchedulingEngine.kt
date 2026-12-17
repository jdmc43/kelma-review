package tech.kelma.app

import tech.kelma.fsrs.Card
import tech.kelma.fsrs.Fsrs7Config
import tech.kelma.fsrs.Scheduler7
import tech.kelma.fsrs.State
import kotlin.time.Duration.Companion.seconds

/**
 * FSRS-7 adapter for kelma-fsrs-v6's `Scheduler7` (fsrs-rs v7.0.0 port with
 * Kelma's policy v6, identical to KelmaSync). Used when the account profile's
 * algorithm is FSRS-7; new and forgotten cards go through the deck's learning
 * and relearning steps as under FSRS-6, then graduate at FSRS-7's interval.
 * Replays pass the account's switch time in [DeckOptions.fsrs7SwitchedAtMillis], and when it turned "Spread out
 * due dates" on in [DeckOptions.fuzzSinceMillis] (policy v4), and "Wait longer after repeated Agains" in
 * [DeckOptions.spacedRetriesSinceMillis] (policy v6; the card's [LocalCardSchedule.againsInRun]).
 */
internal object Fsrs7SchedulingEngine {
    fun review(
        card: SyncCard,
        previous: LocalCardSchedule?,
        rating: Rating,
        reviewedAtMillis: Long,
        options: DeckOptions,
    ): LocalCardSchedule {
        val scheduler = Scheduler7(
            Fsrs7Config(
                parameters = options.fsrs7Parameters,
                desiredRetention = options.desiredRetention,
                learningSteps = options.effectiveLearningStepsSeconds.map { it.seconds },
                relearningSteps = options.effectiveRelearningStepsSeconds.map { it.seconds },
                maximumIntervalDays = options.maximumIntervalDays,
                switchedAtMillis = options.fsrs7SwitchedAtMillis,
                fuzzSinceMillis = options.fuzzSinceMillis,
                spacedRetriesSinceMillis = options.spacedRetriesSinceMillis,
            ),
        )
        val next = scheduler.review(previous.toFsrs7Card(card.cardId, reviewedAtMillis), rating.toFsrsRating(), reviewedAtMillis)
        val phase = when (next.state) {
            State.Learning -> ReviewPhase.Learning
            State.Review -> ReviewPhase.Review
            State.Relearning -> ReviewPhase.Relearning
        }
        val lapse = previous?.phase == ReviewPhase.Review && rating == Rating.Again
        return LocalCardSchedule(
            cardId = card.cardId,
            phase = phase,
            step = next.step,
            dueAtMillis = next.dueAtMillis,
            stability = checkNotNull(next.stability) { "FSRS-7 review produced no stability" },
            difficulty = checkNotNull(next.difficulty) { "FSRS-7 review produced no difficulty" },
            stabilityFast = next.stabilityFast,
            scheduledDays = if (phase == ReviewPhase.Review) {
                ((next.dueAtMillis - reviewedAtMillis) / MillisPerDay)
                    .coerceIn(1L, options.maximumIntervalDays.toLong())
                    .toInt()
            } else {
                0
            },
            repetitions = (previous?.repetitions ?: 0) + 1,
            lapses = (previous?.lapses ?: 0) + if (lapse) 1 else 0,
            lastReviewAtMillis = reviewedAtMillis,
            againsInRun = next.againsInRun,
        )
    }
}

/**
 * A schedule from FSRS-6 (no fast trace) can't continue under FSRS-7; such a
 * card is rebuilt from its history when the profile switches, so here it
 * would only be a stale row. Starting over as new is the safe fallback.
 */
private fun LocalCardSchedule?.toFsrs7Card(cardId: Long, reviewedAtMillis: Long): Card {
    if (this == null || stabilityFast == null) return Card.new(cardId, reviewedAtMillis)
    return Card(
        id = cardId,
        state = when (phase) {
            ReviewPhase.Learning -> State.Learning
            ReviewPhase.Review -> State.Review
            ReviewPhase.Relearning -> State.Relearning
        },
        step = step,
        stability = stability,
        difficulty = difficulty,
        dueAtMillis = dueAtMillis,
        lastReviewAtMillis = lastReviewAtMillis,
        stabilityFast = stabilityFast,
        againsInRun = againsInRun,
    )
}
