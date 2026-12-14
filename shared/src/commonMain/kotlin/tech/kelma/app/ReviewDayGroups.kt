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
    /** Due and new cards answered that day still in a learning step due that day (ReviewDays.kt's steps). */
    val steps: Long = 0,
    val newSteps: Long = 0,
)

/** Decks count only while they are reviewed: answered in the 14 days up to the day. */
internal const val ReviewDaysActiveDays = 14

/**
 * The days of [roots] (each a deck with its subdecks), as Kelma Review allots each day: new cards first, then due
 * cards in what is left of the review limits (new cards count against them too). Every deck's limits hold for it
 * and everything under it, at every level, as in Kelma Review's queue: a deck serves no more than its own limits
 * allow of its own cards and its subdecks' together. [limitsOn] gives a deck's limits as they were that day.
 */
internal fun ReviewDays.rows(roots: Collection<String>, limitsOn: (String, Long) -> DailyLimits): List<ReviewDayRow> {
    val topRoots = roots.filter { root -> roots.none { other -> other != root && root.isDeckOrDescendantOf(other) } }
        .distinct()
    val trees = topRoots.map { root -> DeckTree(root, decks.filterKeys { it.isDeckOrDescendantOf(root) }) }
    return (from..today).mapNotNull { day ->
        val at = (day - from).toInt()
        var due = 0L
        var served = 0L
        var done = 0L
        var newServed = 0L
        var newDone = 0L
        var reviews = 0L
        var steps = 0L
        var newSteps = 0L
        trees.forEach { tree ->
            tree.decks.values.forEach { days ->
                done += days.done[at]
                newDone += days.newDone[at]
                reviews += days.answers[at]
                steps += days.steps[at]
                newSteps += days.newSteps[at]
                if (days.reviewedBy(at)) due += days.due[at]
            }
            val allotted = tree.allot(tree.root, at) { deck -> limitsOn(deck, day) }
            newServed += allotted.newCards
            served += allotted.due
        }
        if (served > 0 || newServed > 0 || reviews > 0 || done > 0 || newDone > 0) {
            ReviewDayRow(day, due, served, done, newServed, newDone, reviews, day in scheduleChanged, steps, newSteps)
        } else {
            null
        }
    }
}

/** A deck and the decks under it that have days, joined by every deck between them. */
private class DeckTree(val root: String, val decks: Map<String, DeckReviewDays>) {
    private val children: Map<String, List<String>> = decks.keys
        .flatMap { deck -> deckHierarchyNames(deck).filter { it.isDeckOrDescendantOf(root) } }
        .distinct()
        .filter { it != root }
        .groupBy { it.substringBeforeLast("::") }

    /** What [deck] serves on the day at [slot]: its own cards and its subdecks', within its own limits. */
    fun allot(deck: String, slot: Int, limitsOn: (String) -> DailyLimits): Allotted {
        val own = decks[deck]?.takeIf { it.reviewedBy(slot) }
        val below = children[deck].orEmpty().map { allot(it, slot, limitsOn) }
        val limits = limitsOn(deck)
        val newCards = minOf(
            (own?.newAvailable?.get(slot) ?: 0L) + below.sumOf(Allotted::newCards),
            limits.newCards.toLong(),
            limits.reviews.toLong(),
        )
        val due = minOf((own?.due?.get(slot) ?: 0L) + below.sumOf(Allotted::due), limits.reviews - newCards)
        return Allotted(newCards, due.coerceAtLeast(0))
    }
}

private data class Allotted(val newCards: Long, val due: Long)

/** Answered in the 14 days up to the day at [slot]. */
private fun DeckReviewDays.reviewedBy(slot: Int): Boolean =
    (maxOf(0, slot - ReviewDaysActiveDays + 1)..slot).any { answers[it] > 0 }

/** The review streak of [roots] (decks with their subdecks), up to today. */
internal fun ReviewDays.streak(roots: Collection<String>, limitsOn: (String, Long) -> DailyLimits): ReviewStreak {
    val byDay = rows(roots, limitsOn).associateBy(ReviewDayRow::day)
    val firstDay = byDay.values.filter { (it.reviews > 0 || it.done > 0) && it.day <= today }.minOfOrNull { it.day }
    val (cards, done) = byDay[today].dayCards(today = true)
    return runReviewStreak(today, firstDay) { day -> byDay[day].streakDay(day, today) }
        .copy(todayCards = cards.toInt(), todayCardsDone = done.toInt())
}
