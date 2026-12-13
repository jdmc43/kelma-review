package tech.kelma.app

data class DailyStudyStats(
    val epochDay: Long,
    val reviews: Int,
    val studiedMillis: Long,
)

data class StudyStats(
    val totalReviews: Int = 0,
    val reviewsToday: Int = 0,
    val studiedMillisToday: Long = 0,
    val totalStudiedMillis: Long = 0,
    val recalledReviews: Int = 0,
    val forgottenReviews: Int = 0,
    /** The review streak (the blue flame) of the stats' decks: ReviewStreak.kt. */
    val streak: ReviewStreak = ReviewStreak(),
    /** For all decks: each deck's streak (a parent's with its subdecks), for the deck list. */
    val deckStreaks: Map<String, ReviewStreak> = emptyMap(),
    val cards: Int = 0,
    val newCards: Int = 0,
    val learningCards: Int = 0,
    val reviewCards: Int = 0,
    val dueCards: Int = 0,
    val matureCards: Int = 0,
    val daily: List<DailyStudyStats> = emptyList(),
    val graphs: StudyGraphs = StudyGraphs(),
) {
    val recallRate: Double?
        get() = (recalledReviews + forgottenReviews).takeIf { it > 0 }
            ?.let { recalledReviews.toDouble() / it }
}

internal data class StudyStatsReview(
    val reviewId: Long,
    val rating: Int,
    val durationMillis: Long,
    val epochDay: Long,
    val deckName: String,
    val kind: Int = ReviewKind.Review,
    /** The interval in days before this review (0 for learning steps). */
    val lastIntervalDays: Int = 0,
    /** Local hour of the review, or -1 when unknown. */
    val hourOfDay: Int = -1,
)

internal fun calculateStudyStats(
    reviews: List<StudyStatsReview>,
    cards: Collection<SyncCard>,
    schedules: Map<Long, LocalCardSchedule>,
    nowMillis: Long,
    chartDays: Int = 30,
    dueDateOverrides: Map<Long, Long> = emptyMap(),
    studyDayPolicy: AccountStudyDayPolicy = AccountStudyDayPolicy(dayStartHour = 0),
    deckName: String? = null,
): StudyStats {
    val scopedReviews = deckName?.let { selected ->
        reviews.filter { it.deckName.isDeckOrDescendantOf(selected) }
    } ?: reviews
    val scopedCards = deckName?.let { selected ->
        cards.filter { it.deckName.isDeckOrDescendantOf(selected) }
    } ?: cards
    val today = studyDayAt(nowMillis, studyDayPolicy)
    val byDay = scopedReviews.groupBy(StudyStatsReview::epochDay)
    val daily = ((today - chartDays + 1)..today).map { day ->
        val events = byDay[day].orEmpty()
        DailyStudyStats(day, events.size, events.sumOf(StudyStatsReview::durationMillis))
    }
    val recalled = scopedReviews.count { it.rating in 2..4 }
    val forgotten = scopedReviews.count { it.rating == 1 }
    val activeCards = scopedCards.filter { it.studyState == CardStudyState.Active }
    val nowSchedules = activeCards.mapNotNull { schedules[it.cardId] }
    return StudyStats(
        totalReviews = scopedReviews.size,
        reviewsToday = byDay[today].orEmpty().size,
        studiedMillisToday = byDay[today].orEmpty().sumOf(StudyStatsReview::durationMillis),
        totalStudiedMillis = scopedReviews.sumOf(StudyStatsReview::durationMillis),
        recalledReviews = recalled,
        forgottenReviews = forgotten,
        cards = scopedCards.size,
        newCards = activeCards.count { it.cardId !in schedules },
        learningCards = nowSchedules.count { it.phase != ReviewPhase.Review },
        reviewCards = nowSchedules.count { it.phase == ReviewPhase.Review },
        dueCards = activeCards.count { card ->
            schedules[card.cardId]?.let { schedule ->
                (dueDateOverrides[card.cardId] ?: schedule.dueAtMillis) <= nowMillis
            } ?: false
        },
        matureCards = nowSchedules.count { it.phase == ReviewPhase.Review && it.scheduledDays >= StableIntervalDays },
        daily = daily,
        graphs = calculateStudyGraphs(scopedReviews, activeCards, schedules, dueDateOverrides, today, studyDayPolicy),
    )
}

internal fun formatStudyDuration(millis: Long): String {
    val totalMinutes = millis.coerceAtLeast(0L) / 60_000L
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours == 0L) "${minutes}m" else "${hours}h ${minutes}m"
}

/**
 * These stats with [deck]'s day as a review that just ended left it ([day]: today's cards done so far), until they
 * are reloaded: the deck list's Done column shows it at once. Never fewer done than the stats had.
 */
internal fun StudyStats.withDeckDay(deck: String, day: ReviewStreak): StudyStats {
    val known = deckStreaks[deck] ?: return this
    val done = maxOf(known.todayCardsDone, minOf(known.todayCards, day.todayCardsDone))
    return copy(deckStreaks = deckStreaks + (deck to known.copy(todayCardsDone = done)))
}

