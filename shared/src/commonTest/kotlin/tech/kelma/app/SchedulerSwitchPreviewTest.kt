package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class SchedulerSwitchPreviewTest {
    private val now = 1_800_000_000_000L
    private fun review(dueAt: Long) = SwitchSchedule(dueAt, learning = false)
    private fun learning(dueAt: Long) = SwitchSchedule(dueAt, learning = true)

    @Test
    fun countsCardsThatWouldBeInLearningAndDueNow() {
        val moves = listOf(
            // A review from weeks ago that FSRS-7 leaves with a sub-day interval: overdue learning now.
            review(now + 10 * MillisPerDay) to learning(now - 20 * MillisPerDay),
            review(now + 10 * MillisPerDay) to learning(now - 3 * MillisPerDay),
            review(now - MillisPerDay) to review(now - MillisPerDay),
            learning(now + 60_000) to review(now + 2 * MillisPerDay),
            review(now + 40 * MillisPerDay) to review(now + 80 * MillisPerDay),
        )
        val preview = summarizeSchedulerSwitch(moves, now, recentReviews = 600)
        assertEquals(5, preview.cardCount)
        assertEquals(1 to 3, preview.dueBefore to preview.dueAfter)
        assertEquals(1 to 2, preview.learningBefore to preview.learningAfter)
        assertEquals(2 to 3, preview.dueNowBefore to preview.dueNowAfter)
        assertEquals(
            listOf(
                "Typical move earlier: 21.5 days.",
                "Typical move later: 21 days.",
                "Due now: 1 → 3 (+2).",
                "In learning or relearning: 1 → 2 cards (+1). Learning cards aren't held back by daily limits.",
                "Due in the next 24 hours: 2 → 3 (+1).",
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
