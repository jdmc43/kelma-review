package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class StatsTextTest {

    @Test
    fun todaySaysWhatWasDoneAndWhatIsWaiting() {
        assertEquals(
            "Today: 42 reviews in 9m · 12 still due",
            statsTodayLine(StudyStats(reviewsToday = 42, studiedMillisToday = 540_000, dueCards = 12)),
        )
        assertEquals("Today: 1 review in 0m · all caught up", statsTodayLine(StudyStats(reviewsToday = 1)))
        assertEquals("Nothing reviewed yet today · 1 card is waiting", statsTodayLine(StudyStats(dueCards = 1)))
        assertEquals(
            "Nothing reviewed yet today · 1,240 cards are waiting",
            statsTodayLine(StudyStats(dueCards = 1_240)),
        )
        assertEquals("Nothing due today · you're all caught up", statsTodayLine(StudyStats()))
        assertEquals("11 new cards to learn · start today", statsTodayLine(StudyStats(newCards = 11)))
    }

    @Test
    fun theStreakIsTheHeadlineAndSaysWhatTodayNeeds() {
        fun stats(current: Int, best: Int = current, today: StreakDay = StreakDay.Missed) =
            StudyStats(streak = ReviewStreak(current, best, today = today, todayDone = today == StreakDay.Met))
        assertEquals("5-day streak", statsStreakHeadline(stats(5, best = 22)))
        assertEquals("Finish today's cards to keep it.", statsStreakDetail(stats(5, best = 22)))
        assertEquals("Done for today. Your best is 22 days.", statsStreakDetail(stats(5, 22, StreakDay.Met)))
        assertEquals("Done for today. Your best yet.", statsStreakDetail(stats(30, 30, StreakDay.Met)))
        assertEquals("Nothing to review today. Your best yet.", statsStreakDetail(stats(3, 3, StreakDay.Rest)))
        assertEquals("Best streak: 22 days", statsStreakHeadline(stats(0, best = 22)))
        assertEquals("Finish a day's cards to start a new one.", statsStreakDetail(stats(0, best = 22)))
        assertEquals("Your streak starts today", statsStreakHeadline(StudyStats()))
    }

    @Test
    fun theHistoryIsOneSentence() {
        assertEquals(
            "You've remembered 90% of 5,595 reviews.",
            statsHistorySentence(StudyStats(totalReviews = 5_595, recalledReviews = 9, forgottenReviews = 1)),
        )
        assertEquals(
            "You've remembered 99% of 1,000 reviews.",
            statsHistorySentence(StudyStats(totalReviews = 1_000, recalledReviews = 999, forgottenReviews = 1)),
        )
        assertEquals("Your reviews will show here.", statsHistorySentence(StudyStats()))
    }

    @Test
    fun theMonthIsOneLine() {
        val days = List(30) { DailyStudyStats(20_757L + it, if (it % 3 == 0) 30 else 0, 0) }.toMutableList()
        days[29] = DailyStudyStats(20_786L, 120, 0) // Nov 29, 2026
        assertEquals(
            "420 reviews on 11 days · about 38 a day when you study · most on Nov 29 (120)",
            statsMonthLine(days),
        )
        assertEquals("No reviews in the last 30 days", statsMonthLine(List(30) { DailyStudyStats(it.toLong(), 0, 0) }))
    }
}
