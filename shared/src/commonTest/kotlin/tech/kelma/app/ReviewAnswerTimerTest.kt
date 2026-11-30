package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class ReviewAnswerTimerTest {
    @Test
    fun theTimerReadsMinutesAndSeconds() {
        assertEquals("0:00", formatAnswerTimer(0))
        assertEquals("0:07", formatAnswerTimer(7_900))
        assertEquals("1:00", formatAnswerTimer(60_000))
        assertEquals("12:05", formatAnswerTimer(725_000))
    }

    @Test
    fun theDeckScreenSummarizesTodaysCardsAndTime() {
        assertEquals("Ready to study", studiedTodaySummary(0, 0))
        assertEquals("Studied 1 card today", studiedTodaySummary(1, 0))
        assertEquals("Studied 3 cards in less than a minute today (5.0s/card)", studiedTodaySummary(3, 15_000))
        assertEquals("Studied 77 cards in 6.3 minutes today (4.9s/card)", studiedTodaySummary(77, 378_000))
        assertEquals("Studied 200 cards in 25 minutes today (7.5s/card)", studiedTodaySummary(200, 1_500_000))
    }
}
