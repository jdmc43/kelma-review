package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class ReviewDayDoneTest {
    private val day = ReviewStreak(current = 4, todayCards = 10, todayCardsDone = 3)

    @Test
    fun theReviewsFinishedCardsAreAddedToTheDayAsItBegan() {
        assertEquals(0.3f, liveDayShare(day, 0))
        assertEquals(0.5f, liveDayShare(day, 2))
        assertEquals(1f, liveDayShare(day, 20), "never past the whole day")
        assertNull(liveDayShare(ReviewStreak(), 3), "a day with nothing to review has no share")
        assertNull(liveDayShare(null, 3))
    }

    @Test
    fun theDeckListShowsTheEndedReviewsDayUntilTheStatsReload() {
        val stats = StudyStats(deckStreaks = mapOf("French" to day, "Spanish" to day))
        val after = stats.withDeckDay("French", day.copy(todayCardsDone = 7))
        assertEquals(7, after.deckStreaks.getValue("French").todayCardsDone)
        assertEquals(day, after.deckStreaks.getValue("Spanish"))
        val fewer = stats.withDeckDay("French", day.copy(todayCardsDone = 1))
        assertEquals(3, fewer.deckStreaks.getValue("French").todayCardsDone, "never fewer done than the stats had")
        assertSame(stats, stats.withDeckDay("German", day))
    }
}
