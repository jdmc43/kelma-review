package tech.kelma.app

/** Review kinds as stored in the review history. */
internal object ReviewKind {
    const val Learn = 0
    const val Review = 1
    const val Relearn = 2
}

/** Pass rates for reviews of cards already in review, split by the interval before the review. */
data class RetentionRow(
    val label: String,
    val youngPassed: Int,
    val youngTotal: Int,
    val maturePassed: Int,
    val matureTotal: Int,
) {
    val totalPassed: Int get() = youngPassed + maturePassed
    val total: Int get() = youngTotal + matureTotal
}

/** How often each answer button was pressed (Forgot, Slow, Normal, Quick) for one kind of card. */
data class AnswerButtonRow(val label: String, val counts: List<Int>) {
    val total: Int get() = counts.sum()
    val correctRate: Double? get() = total.takeIf { it > 0 }?.let { (it - counts.first()).toDouble() / it }
}

data class HourStats(val hour: Int, val reviews: Int, val correct: Int)

data class IntervalBucket(val label: String, val count: Int)

data class StudyGraphs(
    /** One entry per study day, oldest first, ending today. */
    val heatmap: List<DailyStudyStats> = emptyList(),
    val longestStreakDays: Int = 0,
    val daysStudiedLastYear: Int = 0,
    /** Cards due per day: index 0 is today (overdue included), 1 tomorrow, and so on. */
    val futureDue: List<Int> = emptyList(),
    val retention: List<RetentionRow> = emptyList(),
    val answerButtons: List<AnswerButtonRow> = emptyList(),
    /** Reviews by local hour over the last 30 days. */
    val hours: List<HourStats> = emptyList(),
    val intervals: List<IntervalBucket> = emptyList(),
)

internal const val HeatmapDays = 53 * 7
internal const val FutureDueDays = 30
private const val MatureDays = 21

internal fun calculateStudyGraphs(
    reviews: List<StudyStatsReview>,
    activeCards: List<SyncCard>,
    schedules: Map<Long, LocalCardSchedule>,
    dueDateOverrides: Map<Long, Long>,
    today: Long,
    studyDayPolicy: AccountStudyDayPolicy,
): StudyGraphs {
    val byDay = reviews.groupBy(StudyStatsReview::epochDay)
    val heatmap = ((today - HeatmapDays + 1)..today).map { day ->
        val events = byDay[day].orEmpty()
        DailyStudyStats(day, events.size, events.sumOf(StudyStatsReview::durationMillis))
    }
    return StudyGraphs(
        heatmap = heatmap,
        longestStreakDays = longestStreak(byDay.keys),
        daysStudiedLastYear = byDay.keys.count { it in (today - 364)..today },
        futureDue = futureDue(activeCards, schedules, dueDateOverrides, today, studyDayPolicy),
        retention = retentionRows(reviews, today),
        answerButtons = answerButtonRows(reviews.filter { it.epochDay > today - 365 }),
        hours = hourStats(reviews.filter { it.epochDay > today - 30 }),
        intervals = intervalBuckets(activeCards.mapNotNull { schedules[it.cardId] }),
    )
}

private fun longestStreak(days: Set<Long>): Int {
    var longest = 0
    var current = 0
    var previous: Long? = null
    days.sorted().forEach { day ->
        current = if (previous == day - 1) current + 1 else 1
        longest = maxOf(longest, current)
        previous = day
    }
    return longest
}

private fun futureDue(
    cards: List<SyncCard>,
    schedules: Map<Long, LocalCardSchedule>,
    overrides: Map<Long, Long>,
    today: Long,
    policy: AccountStudyDayPolicy,
): List<Int> {
    val counts = IntArray(FutureDueDays)
    cards.forEach { card ->
        val schedule = schedules[card.cardId] ?: return@forEach
        val offset = (studyDayAt(overrides[card.cardId] ?: schedule.dueAtMillis, policy) - today).coerceAtLeast(0)
        if (offset < FutureDueDays) counts[offset.toInt()]++
    }
    return counts.toList()
}

private fun retentionRows(reviews: List<StudyStatsReview>, today: Long): List<RetentionRow> {
    val reviewed = reviews.filter { it.kind == ReviewKind.Review }
    val periods = listOf(
        "Today" to today..today,
        "Yesterday" to (today - 1)..(today - 1),
        "Last week" to (today - 6)..today,
        "Last month" to (today - 29)..today,
        "Last year" to (today - 364)..today,
        "All time" to Long.MIN_VALUE..today,
    )
    return periods.map { (label, range) ->
        val inRange = reviewed.filter { it.epochDay in range }
        val (young, mature) = inRange.partition { it.lastIntervalDays < MatureDays }
        RetentionRow(label, young.count { it.rating > 1 }, young.size, mature.count { it.rating > 1 }, mature.size)
    }
}

private fun answerButtonRows(reviews: List<StudyStatsReview>): List<AnswerButtonRow> {
    fun counts(group: List<StudyStatsReview>) = (1..4).map { rating -> group.count { it.rating == rating } }
    val learning = reviews.filter { it.kind == ReviewKind.Learn || it.kind == ReviewKind.Relearn }
    val reviewed = reviews.filter { it.kind == ReviewKind.Review }
    return listOf(
        AnswerButtonRow("Learning", counts(learning)),
        AnswerButtonRow("Young", counts(reviewed.filter { it.lastIntervalDays < MatureDays })),
        AnswerButtonRow("Mature", counts(reviewed.filter { it.lastIntervalDays >= MatureDays })),
    )
}

private fun hourStats(reviews: List<StudyStatsReview>): List<HourStats> {
    val byHour = reviews.filter { it.hourOfDay in 0..23 }.groupBy(StudyStatsReview::hourOfDay)
    return (0..23).map { hour ->
        val events = byHour[hour].orEmpty()
        HourStats(hour, events.size, events.count { it.rating > 1 })
    }
}

private val IntervalRanges = listOf(
    "1 day" to 0..1,
    "2–3 days" to 2..3,
    "4–7 days" to 4..7,
    "1–2 weeks" to 8..14,
    "2–4 weeks" to 15..30,
    "1–3 months" to 31..90,
    "3–6 months" to 91..180,
    "6–12 months" to 181..365,
    "Over a year" to 366..Int.MAX_VALUE,
)

private fun intervalBuckets(schedules: List<LocalCardSchedule>): List<IntervalBucket> {
    val days = schedules.filter { it.phase == ReviewPhase.Review }.map { it.scheduledDays }
    return IntervalRanges.map { (label, range) -> IntervalBucket(label, days.count { it in range }) }
}
