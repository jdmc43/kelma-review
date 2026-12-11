package tech.kelma.app

/** A deck's daily limits on a day: new cards, and reviews (which new cards count against too). */
internal data class DailyLimits(val newCards: Int, val reviews: Int)

/** A study day of a deck (with its subdecks), or of several, as Kelma Review serves it. */
internal data class ReviewDayRow(
    val day: Long,
    val due: Long = 0,
    val served: Long = 0,
    val done: Long = 0,
    val newServed: Long = 0,
    val newDone: Long = 0,
    val reviews: Long = 0,
    val scheduleChanged: Boolean = false,
)

/** Decks count only while they are reviewed: answered in the 14 days up to the day. */
internal const val ReviewDaysActiveDays = 14

/**
 * The days of [roots] (each a deck with its subdecks), as Kelma Review allots each day (KelmaSync's groups): new
 * cards first, within the new-card limits of each deck and of its root (counting against the review limits), then
 * due cards in what is left of the review limits. [limitsOn] gives a deck's limits as they were that day.
 */
internal fun ReviewDays.rows(roots: Collection<String>, limitsOn: (String, Long) -> DailyLimits): List<ReviewDayRow> {
    val topRoots = roots.filter { root -> roots.none { other -> other != root && root.isDeckOrDescendantOf(other) } }
        .distinct()
    val members = topRoots.associateWith { root ->
        decks.filterKeys { it.isDeckOrDescendantOf(root) }.entries.map { it.key to it.value }
    }
    return (from..today).mapNotNull { day ->
        val at = (day - from).toInt()
        var due = 0L
        var served = 0L
        var done = 0L
        var newServed = 0L
        var newDone = 0L
        var reviews = 0L
        topRoots.forEach { root ->
            var rootServed = 0L
            var rootNewServed = 0L
            members.getValue(root).forEach { (deck, days) ->
                done += days.done[at]
                newDone += days.newDone[at]
                reviews += days.answers[at]
                if (!days.reviewedBy(at)) return@forEach
                val limits = limitsOn(deck, day)
                due += days.due[at]
                val deckNew = minOf(limits.newCards.toLong(), days.newAvailable[at], limits.reviews.toLong())
                rootNewServed += deckNew
                rootServed += minOf(days.due[at], limits.reviews - deckNew)
            }
            val rootLimits = limitsOn(root, day)
            rootNewServed = minOf(rootNewServed, rootLimits.newCards.toLong(), rootLimits.reviews.toLong())
            served += minOf(rootServed, rootLimits.reviews - rootNewServed).coerceAtLeast(0)
            newServed += rootNewServed
        }
        if (served > 0 || newServed > 0 || reviews > 0 || done > 0 || newDone > 0) {
            ReviewDayRow(day, due, served, done, newServed, newDone, reviews, day in scheduleChanged)
        } else {
            null
        }
    }
}

/** Answered in the 14 days up to the day at [slot]. */
private fun DeckReviewDays.reviewedBy(slot: Int): Boolean =
    (maxOf(0, slot - ReviewDaysActiveDays + 1)..slot).any { answers[it] > 0 }

/** The review streak of [roots] (decks with their subdecks), up to today. */
internal fun ReviewDays.streak(roots: Collection<String>, limitsOn: (String, Long) -> DailyLimits): ReviewStreak {
    val byDay = rows(roots, limitsOn).associateBy(ReviewDayRow::day)
    val firstDay = byDay.values.filter { (it.reviews > 0 || it.done > 0) && it.day <= today }.minOfOrNull { it.day }
    val (cards, done) = byDay[today].dayCards
    return runReviewStreak(today, firstDay) { day -> byDay[day].streakDay(day, today) }
        .copy(todayCards = cards.toInt(), todayCardsDone = done.toInt())
}
