package tech.kelma.app

/*
 * What the stats say, in the words a person would use: today in one line, the streak as the headline, and the
 * history as one sentence, so the screen reads before it is studied.
 */

/** "12 reviews", "1 review": [count] with its noun, grouped in thousands. */
internal fun countOf(count: Int, noun: String): String =
    "${groupedCount(count)} ${if (count == 1) noun else "${noun}s"}"

/** Today in one line: what was done, and what is still waiting. */
internal fun statsTodayLine(stats: StudyStats): String {
    val due = stats.dueCards
    return when {
        stats.reviewsToday > 0 && due > 0 ->
            "Today: ${countOf(stats.reviewsToday, "review")} in ${formatStudyDuration(stats.studiedMillisToday)} · " +
                "${groupedCount(due)} still due"
        stats.reviewsToday > 0 -> "Today: ${countOf(stats.reviewsToday, "review")} in " +
            "${formatStudyDuration(stats.studiedMillisToday)} · all caught up"
        due > 0 -> "Nothing reviewed yet today · ${countOf(due, "card")} ${if (due == 1) "is" else "are"} waiting"
        stats.newCards > 0 && stats.totalReviews == 0 -> "${countOf(stats.newCards, "new card")} to learn · start today"
        else -> "Nothing due today · you're all caught up"
    }
}

/** The headline: the streak when there is one, else how to start (or win back) one. */
internal fun statsStreakHeadline(stats: StudyStats): String = when {
    stats.currentStreakDays > 0 -> "${stats.currentStreakDays}-day streak"
    stats.graphs.longestStreakDays > 0 -> "Best streak: ${countOf(stats.graphs.longestStreakDays, "day")}"
    else -> "Your streak starts today"
}

/** The line under the headline. */
internal fun statsStreakDetail(stats: StudyStats): String = when {
    stats.currentStreakDays > 0 && stats.graphs.longestStreakDays > stats.currentStreakDays ->
        "Your best is ${countOf(stats.graphs.longestStreakDays, "day")}. Keep going."
    stats.currentStreakDays > 0 && stats.currentStreakDays >= 7 -> "Your best yet. Keep going."
    stats.currentStreakDays > 0 -> "Study again tomorrow to keep it."
    stats.graphs.longestStreakDays > 0 -> "Review a card today to start a new one."
    else -> "Review a card a day and watch it grow."
}

/** The history in one sentence: "You've remembered 90% of 5,595 reviews." */
internal fun statsHistorySentence(stats: StudyStats): String {
    val rate = stats.recallRate ?: return "Your reviews will show here."
    return "You've remembered ${percent(rate)} of ${countOf(stats.totalReviews, "review")}."
}

/** The last 30 days in one line: total, a typical day, and the busiest one. */
internal fun statsMonthLine(days: List<DailyStudyStats>): String {
    val total = days.sumOf(DailyStudyStats::reviews)
    if (total == 0) return "No reviews in the last 30 days"
    val studied = days.count { it.reviews > 0 }
    val busiest = days.maxBy(DailyStudyStats::reviews)
    val busiestDay = formatStudyDate(busiest.epochDay).substringBeforeLast(',')
    return "${countOf(total, "review")} on ${countOf(studied, "day")} · about ${groupedCount(total / studied)} a day " +
        "when you study · most on $busiestDay (${groupedCount(busiest.reviews)})"
}

/** 0.9 → "90%"; never rounds up to 100% unless every review was remembered. */
internal fun percent(rate: Double): String = "${(rate * 100).toInt()}%"
