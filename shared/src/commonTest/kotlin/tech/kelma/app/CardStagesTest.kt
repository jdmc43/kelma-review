package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class CardStagesTest {
    @Test
    fun aCardsStageFollowsItsSchedule() {
        assertEquals(CardStage.Unreviewed, cardStageOf(null))
        assertEquals(CardStage.InReview, cardStageOf(schedule(ReviewPhase.Learning, days = 0)))
        assertEquals(CardStage.InReview, cardStageOf(schedule(ReviewPhase.Relearning, days = 30)))
        assertEquals(CardStage.Memorizing, cardStageOf(schedule(ReviewPhase.Review, days = StableIntervalDays - 1)))
        assertEquals(CardStage.Stable, cardStageOf(schedule(ReviewPhase.Review, days = StableIntervalDays)))
    }

    @Test
    fun aDecksCardsAreCountedByStageWithSuspendedCardsApart() {
        val cards = listOf(
            SyncCard(1, "a", "French"),
            SyncCard(2, "b", "French"),
            SyncCard(3, "c", "French"),
            SyncCard(4, "d", "French", studyState = CardStudyState.Suspended),
        )
        val schedules = mapOf(
            2L to schedule(ReviewPhase.Review, days = 3).copy(cardId = 2),
            4L to schedule(ReviewPhase.Review, days = 40).copy(cardId = 4),
        )

        val counts = cardStageCounts(cards, schedules)

        assertEquals(CardStageCounts(unreviewed = 2, memorizing = 1, suspended = 1), counts)
        assertEquals("2 unreviewed, 1 memorizing, 1 suspended", counts.spoken())
        assertEquals("No cards", CardStageCounts().spoken())
    }

    private fun schedule(phase: ReviewPhase, days: Int) = LocalCardSchedule(
        cardId = 1,
        phase = phase,
        dueAtMillis = 0,
        stability = 1.0,
        difficulty = 5.0,
        scheduledDays = days,
        repetitions = 1,
        lapses = 0,
        lastReviewAtMillis = 0,
    )
}
