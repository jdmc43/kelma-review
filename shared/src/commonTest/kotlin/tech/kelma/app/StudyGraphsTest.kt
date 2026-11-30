package tech.kelma.app

import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class StudyGraphsTest {
    private val policy = AccountStudyDayPolicy(dayStartHour = 0)
    private val today = 20_000L

    private fun review(day: Long, rating: Int, kind: Int = ReviewKind.Review, lastInterval: Int = 5, hour: Int = 9) =
        StudyStatsReview(
            reviewId = day * MillisPerDay + hour * 3_600_000L,
            rating = rating,
            durationMillis = 4_000,
            epochDay = day,
            deckName = "Deck",
            kind = kind,
            lastIntervalDays = lastInterval,
            hourOfDay = hour,
        )

    private fun graphs(
        reviews: List<StudyStatsReview>,
        cards: List<SyncCard> = emptyList(),
        schedules: Map<Long, LocalCardSchedule> = emptyMap(),
    ) = calculateStudyGraphs(reviews, cards, schedules, emptyMap(), today, policy)

    @Test
    fun theHeatmapCoversFiftyThreeWeeksEndingTodayAndCountsStreaks() {
        val days = listOf(today, today - 1, today - 2, today - 10, today - 11, today - 12, today - 13, today - 400)
        val result = graphs(days.map { review(it, 3) } + review(today, 1))
        assertEquals(HeatmapDays, result.heatmap.size)
        assertEquals(today, result.heatmap.last().epochDay)
        assertEquals(today - HeatmapDays + 1, result.heatmap.first().epochDay)
        assertEquals(2, result.heatmap.last().reviews)
        assertEquals(8_000, result.heatmap.last().studiedMillis)
        assertEquals(4, result.longestStreakDays)
        assertEquals(7, result.daysStudiedLastYear)
    }

    @Test
    fun trueRetentionCountsOnlyReviewsOfCardsInReviewSplitYoungAndMature() {
        val reviews = listOf(
            review(today, 3, lastInterval = 5),
            review(today, 1, lastInterval = 5),
            review(today, 4, lastInterval = 40),
            review(today - 1, 3, lastInterval = 30),
            review(today, 1, kind = ReviewKind.Learn, lastInterval = 0),
            review(today - 100, 2, lastInterval = 2),
        )
        val rows = graphs(reviews).retention.associateBy(RetentionRow::label)
        assertEquals(RetentionRow("Today", 1, 2, 1, 1), rows.getValue("Today"))
        assertEquals(RetentionRow("Yesterday", 0, 0, 1, 1), rows.getValue("Yesterday"))
        assertEquals(RetentionRow("Last week", 1, 2, 2, 2), rows.getValue("Last week"))
        assertEquals(5, rows.getValue("All time").total)
        assertEquals(4, rows.getValue("All time").totalPassed)
    }

    @Test
    fun answerButtonsAndHoursGroupReviewsAndShowHowManyWereCorrect() {
        val reviews = listOf(
            review(today, 1, kind = ReviewKind.Learn, hour = 8),
            review(today, 3, kind = ReviewKind.Relearn, hour = 8),
            review(today, 3, lastInterval = 3, hour = 21),
            review(today, 2, lastInterval = 3, hour = 21),
            review(today, 4, lastInterval = 50, hour = 21),
            review(today - 40, 1, lastInterval = 50, hour = 21),
        )
        val result = graphs(reviews)
        assertEquals(
            listOf(
                AnswerButtonRow("Learning", listOf(1, 0, 1, 0)),
                AnswerButtonRow("Young", listOf(0, 1, 1, 0)),
                AnswerButtonRow("Mature", listOf(1, 0, 0, 1)),
            ),
            result.answerButtons,
        )
        assertEquals(0.5, result.answerButtons[0].correctRate)
        assertEquals(HourStats(8, 2, 1), result.hours[8])
        assertEquals(HourStats(21, 3, 3), result.hours[21]) // the review 40 days ago is outside the month
        assertEquals(24, result.hours.size)
    }

    @Test
    fun futureDueAndIntervalsComeFromTheCardsSchedules() {
        val cards = (1L..5L).map { SyncCard(cardId = it, noteGuid = "n$it", deckName = "Deck", scheduling = buildJsonObject {}) }
        val now = today * MillisPerDay + 12 * 3_600_000L
        fun schedule(id: Long, dueInDays: Long, interval: Int) = LocalCardSchedule(
            id, ReviewPhase.Review, now + dueInDays * MillisPerDay, 10.0, 5.0, interval,
            repetitions = 3, lapses = 0, lastReviewAtMillis = now - MillisPerDay,
        )
        val schedules = mapOf(
            1L to schedule(1, -3, 1), // overdue: counts today
            2L to schedule(2, 0, 3),
            3L to schedule(3, 1, 10),
            4L to schedule(4, 29, 200),
            5L to schedule(5, 45, 400), // beyond the 30-day chart
        )
        val result = graphs(emptyList(), cards, schedules)
        assertEquals(FutureDueDays, result.futureDue.size)
        assertEquals(2, result.futureDue[0])
        assertEquals(1, result.futureDue[1])
        assertEquals(1, result.futureDue[29])
        val intervals = result.intervals.associate { it.label to it.count }
        assertEquals(1, intervals.getValue("1 day"))
        assertEquals(1, intervals.getValue("2–3 days"))
        assertEquals(1, intervals.getValue("1–2 weeks"))
        assertEquals(1, intervals.getValue("6–12 months"))
        assertEquals(1, intervals.getValue("Over a year"))
    }

    @Test
    fun heatmapRowsAreWeekdaysAndLevelsFollowTheBusierDays() {
        // 1970-01-01 (epoch day 0) was a Thursday: three empty cells above it.
        assertEquals(3, heatmapLead(0))
        assertEquals(0, heatmapLead(4)) // Monday 1970-01-05
        assertEquals(listOf(0, 1, 1, 2, 3, 4), heatmapLevels(listOf(0, 1, 2, 5, 9, 30)))
        assertEquals(listOf(0, 0), heatmapLevels(listOf(0, 0)))
        assertEquals("Nov 29, 2026", formatStudyDate(20_786))
    }

    @Test
    fun reviewCountsAreGroupedByThousands() {
        assertEquals("5", groupedCount(5))
        assertEquals("5,053", groupedCount(5_053))
        assertEquals("25,696", groupedCount(25_696))
        assertEquals("1,234,567", groupedCount(1_234_567))
    }
}
