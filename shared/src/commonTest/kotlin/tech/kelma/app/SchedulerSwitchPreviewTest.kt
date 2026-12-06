package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class SchedulerSwitchPreviewTest {
    private val now = 1_800_000_000_000L // 08:00 UTC; the study day starts at 4 am
    private val policy = AccountStudyDayPolicy()

    private fun schedule(phase: ReviewPhase, dueAt: Long, lastReviewAt: Long, scheduledDays: Int = 0) =
        LocalCardSchedule(
            cardId = 1, phase = phase, dueAtMillis = dueAt, stability = 1.0, difficulty = 5.0,
            scheduledDays = scheduledDays, repetitions = 1, lapses = 0, lastReviewAtMillis = lastReviewAt,
        ).switchSchedule(now, policy)

    private fun review(dueAt: Long) = schedule(ReviewPhase.Review, dueAt, dueAt - 10 * MillisPerDay, 10)
    private fun learning(dueAt: Long) = schedule(ReviewPhase.Learning, dueAt, dueAt - 9 * 60_000L)

    @Test
    fun countsCardsThatWouldBeInLearningAndDueNow() {
        val moves = listOf(
            // A review from weeks ago that FSRS-7 leaves with a sub-day interval: overdue learning now.
            review(now + 10 * MillisPerDay) to learning(now - 20 * MillisPerDay),
            review(now + 10 * MillisPerDay) to learning(now - 3 * MillisPerDay),
            review(now - MillisPerDay) to review(now - MillisPerDay),
            // Due in a minute: due now (learning ahead), as the deck list counts it.
            learning(now + 60_000) to review(now + 2 * MillisPerDay),
            review(now + 40 * MillisPerDay) to review(now + 80 * MillisPerDay),
            // A review due at 11:00 today is due from the study day's start.
            review(now + 3 * 3_600_000L) to review(now + 3 * 3_600_000L),
        )
        val preview = summarizeSchedulerSwitch(moves, now, recentReviews = 600)
        assertEquals(6, preview.cardCount)
        assertEquals(3 to 4, preview.dueBefore to preview.dueAfter)
        assertEquals(1 to 2, preview.learningBefore to preview.learningAfter)
        assertEquals(3 to 4, preview.dueNowBefore to preview.dueNowAfter)
        assertEquals(
            listOf(
                "Typical move earlier: 21.5 days.",
                "Typical move later: 21 days.",
                "Due now: 3 → 4 (+1).",
                "In learning or relearning: 1 → 2 cards (+1). Learning cards aren't held back by daily limits.",
                "Due in the next 24 hours: 3 → 4 (+1).",
            ),
            preview.details,
        )
    }

    @Test
    fun unchangedAndFallingCountsReadPlainly() {
        val moves = List(1_200) { review(now - MillisPerDay) to review(now + 3 * MillisPerDay) } +
            listOf(learning(now - 60_000) to learning(now - 60_000))
        val preview = summarizeSchedulerSwitch(moves, now, recentReviews = 0)
        assertEquals("0 cards move earlier, 1,200 later; 1 stay within a day.", preview.headline)
        assertEquals(
            listOf(
                "Typical move later: 4 days.",
                "Due now: 1,201 → 1 (−1,200).",
                "In learning or relearning: 1 card, unchanged.",
                "Due in the next 24 hours: 1,201 → 1 (−1,200).",
            ),
            preview.details,
        )
        assertEquals(emptyList(), summarizeSchedulerSwitch(emptyList(), now, 0).details)
    }
}
