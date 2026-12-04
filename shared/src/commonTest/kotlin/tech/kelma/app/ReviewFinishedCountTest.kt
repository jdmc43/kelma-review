package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "N done" counts cards answered in this review that are out of review for today. */
class ReviewFinishedCountTest {
    private val now = 1_000_000_000L
    private val cutoff = now + 6 * 60 * 60_000L // the next study day starts in six hours

    @Test
    fun aReviewThatLeavesTodaysQueueIsFinished() {
        val session = start(1, 2).rate(Rating.Good, review(1))

        assertEquals(1, session.finishedCount)
    }

    @Test
    fun aNewCardInALearningStepDueTodayIsNotFinishedUntilItGraduates() {
        var session = start(1, 2).rate(Rating.Again, learning(1, dueInMinutes = 1))
        assertEquals(0, session.finishedCount)

        session = session.rate(Rating.Good, review(2))
        assertEquals(1, session.finishedCount)
        assertEquals(1L, session.currentCard?.id, "the learning card came back")

        session = session.rate(Rating.Good, learning(1, dueInMinutes = 10, step = 1))
        assertEquals(1, session.finishedCount, "a second step today is still learning")
        session = session.advanceTime(now + 10 * 60_000L).rate(Rating.Good, review(1))
        assertEquals(2, session.finishedCount, "graduated")
    }

    @Test
    fun aLearningStepOnALaterDayFinishesTheCardForToday() {
        // A one-day step, or a step that falls after the next study day starts, leaves today's queue.
        val session = start(1, 2)
            .rate(Rating.Good, learning(1, dueInMinutes = 24 * 60))
            .rate(Rating.Good, learning(2, dueInMinutes = 6 * 60 + 1))

        assertEquals(2, session.finishedCount)
        assertTrue(session.isComplete)
    }

    @Test
    fun aLapseRelearnsTodayAndCountsOnceItIsRelearned() {
        var session = start(1).rate(Rating.Again, learning(1, dueInMinutes = 10, phase = ReviewPhase.Relearning))
        assertEquals(0, session.finishedCount)

        session = session.advanceTime(now + 10 * 60_000L).rate(Rating.Good, review(1))
        assertEquals(1, session.finishedCount)
    }

    @Test
    fun undoTakesBackOnlyTheAnswerThatFinishedTheCard() {
        var session = start(1, 2).rate(Rating.Good, review(1))
        assertEquals(1, session.finishedCount)

        session = session.restoreLastAnswer(ReviewCard(1, "front 1", "back 1"))
        assertEquals(0, session.finishedCount)
        assertEquals(1L, session.currentCard?.id)

        session = session.rate(Rating.Again, learning(1, dueInMinutes = 1))
        session = session.restoreLastAnswer(ReviewCard(1, "front 1", "back 1"))
        assertEquals(0, session.finishedCount, "undoing a learning answer changes nothing")

        session = session.rate(Rating.Easy, review(1)).rate(Rating.Good, review(2))
        assertEquals(2, session.finishedCount)
        session = session.restoreLastAnswer(ReviewCard(2, "front 2", "back 2"))
        assertEquals(1, session.finishedCount)
    }

    @Test
    fun aDeckWhoseLimitIsReachedCountsOnlyWhatWasFinished() {
        // The deck's limit admitted two new cards. Once both are answered no other card is shown, and the
        // deck refresh that follows (only the learning card left) does not change the count.
        var session = start(1, 2)
            .rate(Rating.Easy, review(1))
            .rate(Rating.Again, learning(2, dueInMinutes = 1))
        assertEquals(1, session.finishedCount)

        val later = now + 60_000L
        session = session.reconcileLearningQueue(
            listOf(card(2)),
            mapOf(2L to learning(2, dueInMinutes = 1)),
            later,
        ).advanceTime(later)
        assertEquals(1, session.finishedCount)

        session = session.rate(Rating.Good, review(2))
        assertEquals(2, session.finishedCount)
        assertTrue(session.isComplete)
    }

    private fun start(vararg ids: Long): ReviewSession =
        ReviewSession.start(ids.map(::card), emptyMap(), now)

    private fun card(id: Long) = ReviewCard(id, "front $id", "back $id")

    private fun ReviewSession.rate(rating: Rating, schedule: LocalCardSchedule): ReviewSession =
        revealAnswer().answer(rating, schedule, schedule.lastReviewAtMillis, cutoff)

    private fun review(cardId: Long) = schedule(cardId, ReviewPhase.Review, now + MillisPerDay, step = null)

    private fun learning(
        cardId: Long,
        dueInMinutes: Int,
        step: Int = 0,
        phase: ReviewPhase = ReviewPhase.Learning,
    ) = schedule(cardId, phase, now + dueInMinutes * 60_000L, step)

    private fun schedule(cardId: Long, phase: ReviewPhase, dueAtMillis: Long, step: Int?) = LocalCardSchedule(
        cardId = cardId,
        phase = phase,
        dueAtMillis = dueAtMillis,
        stability = 1.0,
        difficulty = 5.0,
        scheduledDays = if (phase == ReviewPhase.Review) 1 else 0,
        repetitions = 1,
        lapses = if (phase == ReviewPhase.Relearning) 1 else 0,
        lastReviewAtMillis = now,
        step = step,
    )
}
