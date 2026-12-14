package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Today as the reviewer counts it: a card still in a learning step due today, failed or new and started, isn't done
 * yet; a day over counts it once answered. KelmaSync's TestReviewDaysTodayLearningSteps (review_days_test.go) has the
 * same history and numbers.
 */
class ReviewDayTodayTest {
    private val today = 1_000L
    private val dayMillis = 86_400_000L
    private val dayOf = { millis: Long -> millis.floorDiv(dayMillis) }

    /** k days before today, at an hour. */
    private fun at(k: Int, hour: Int = 10) = (today - k) * dayMillis + hour * 3_600_000L

    private fun answer(k: Int, interval: Int, ease: Int = 3, kind: Int = 1, card: Int = 0) =
        ReviewDayEvent(at(k) + card, today - k, at(k) + card, interval, ease, kind)

    private fun card(id: Int, deck: String, vararg events: ReviewDayEvent, createdK: Int? = null) =
        ReviewDayCard(CardKey("guid-$id", 0), deck, events.map { it.copy(deck = deck) }, createdK?.let { today - it })

    @Test
    fun todayACardStillInALearningStepDueTodayIsNotDoneYetAPastDayCountsItOnceAnswered() {
        val limits = { _: String, _: Long -> DailyLimits(20, 200) }
        fun later(k: Int, hour: Int, interval: Int, kind: Int, card: Int) =
            ReviewDayEvent(at(k, hour) + card, today - k, at(k, hour) + card, interval, 3, kind)
        val failed = card(1, "Deck", answer(3, 3), answer(0, -600, ease = 1, kind = 1), createdK = 3)
        val started = card(2, "Deck", answer(0, -60, kind = 0, card = 2), createdK = 0)
        val reviewed = card(3, "Deck", answer(3, 3, card = 3), answer(0, 5, card = 3), createdK = 3)
        // Yesterday a failed card's step was left for the next day: the day counts it answered (KelmaSync's rule).
        val leftYesterday = card(
            4, "Deck", answer(4, 3, card = 4), answer(1, -600, ease = 1, card = 4), later(0, 9, 4, 2, 4), createdK = 4,
        )
        val underWay = reviewDays(listOf(failed, started, reviewed, leftYesterday), today, dayOf).streak(listOf("Deck"), limits)
        // Today: 3 due (the failed card, the reviewed one, yesterday's left step) and 1 new; 2 still in their steps.
        assertEquals(4, underWay.todayCards)
        assertEquals(2, underWay.todayCardsDone)
        assertEquals(StreakDay.Short, underWay.today)
        assertEquals(false, underWay.todayDone)
        assertEquals(3, underWay.current, "yesterday counts: its card was answered")
        // Both leave today's steps: the day is done.
        val finished = listOf(
            failed.copy(events = failed.events + later(0, 11, 1, 2, 1)),
            started.copy(events = started.events + later(0, 11, 1, 0, 2)),
            reviewed,
            leftYesterday,
        )
        val done = reviewDays(finished, today, dayOf).streak(listOf("Deck"), limits)
        assertEquals(4, done.todayCardsDone)
        assertEquals(true, done.todayDone)
        assertEquals(4, done.current)
    }
}
