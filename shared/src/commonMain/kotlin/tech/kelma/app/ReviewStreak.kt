package tech.kelma.app

/**
 * The review streak: Kelma's blue flame, as Kelma Immersion and kelma.tech show it (their streak engine,
 * services/progress-streak.js, with services/progress.js's review rule). A day counts when the whole day Kelma
 * Review serves is done: its new cards and its due cards. Today, as the reviewer counts it, a card still in a learning
 * step due today (failed, or new and started) isn't done yet; a day over counts it once answered, as KelmaSync does. A
 * day with nothing to review rests: it neither counts nor breaks the streak. A missed day uses a freeze when there is one: one to start, one more for every 7 days that
 * count, at most 2 held. A short day Kelma's own schedule change made (ReviewDays.kt) rests too.
 *
 * Kelma Review works it out on the device from the review history, so it needs no account and no connection; the
 * days are KelmaSync's review days (ReviewDays.kt), the same ones the website's flame reads.
 */
enum class StreakDay { Met, Rest, Short, Missed }

internal const val StreakStartFreezes = 1
internal const val StreakMaxFreezes = 2
internal const val StreakFreezeEvery = 7

data class ReviewStreak(
    val current: Int = 0,
    val best: Int = 0,
    val freezes: Int = StreakStartFreezes,
    /** Days that count until the next freeze; null while the most are held. */
    val nextFreezeIn: Int? = StreakFreezeEvery,
    /** Today so far: Met once done, Rest with nothing to review, else still to do. */
    val today: StreakDay = StreakDay.Rest,
    /** Today counts already. */
    val todayDone: Boolean = false,
    /** Today's cards as the day rule counts them: the cards the day holds, and how many are done. */
    val todayCards: Int = 0,
    val todayCardsDone: Int = 0,
) {
    /** How much of today is done, 0 to 1; null when today holds nothing to review. */
    val todayShare: Float? get() = if (todayCards > 0) todayCardsDone.toFloat() / todayCards else null
}

/**
 * A day's cards (new and due, as served) and how many of them are done, each kind up to what was served. [today]:
 * as the reviewer counts the day still under way, a card in a learning step due today (failed, or new and started)
 * isn't done yet; a day over counts a card done once answered, as KelmaSync's summary does.
 */
internal fun ReviewDayRow?.dayCards(today: Boolean = false): Pair<Long, Long> {
    val served = (this?.served ?: 0).coerceAtLeast(0)
    val newServed = (this?.newServed ?: 0).coerceAtLeast(0)
    // As KelmaSync's summary gives today's done and new_done: without the cards still in a step, then capped.
    val done = (this?.done ?: 0) - if (today) this?.steps ?: 0 else 0
    val newDone = (this?.newDone ?: 0) - if (today) this?.newSteps ?: 0 else 0
    return (served + newServed) to done.coerceIn(0, served) + newDone.coerceIn(0, newServed)
}

/** One study day of a deck (or decks), as Kelma Review serves it: ReviewDayRow from ReviewDayGroups.kt. */
internal fun ReviewDayRow?.streakDay(day: Long, today: Long): StreakDay {
    val (total, done) = dayCards(today = day == today)
    if (total <= 0) return StreakDay.Rest
    return when {
        done >= total -> StreakDay.Met
        // Kelma's schedule change made the day short (the switch's new cards and steps can be more than a day).
        done > 0 && this?.scheduleChanged == true && day < today -> StreakDay.Rest
        done > 0 -> StreakDay.Short
        else -> StreakDay.Missed
    }
}

/**
 * The streak up to [today], from the first day with an answer ([firstDay], null for none). [stateOf] says what each
 * day was; today, until it counts, neither adds nor breaks.
 */
internal fun runReviewStreak(today: Long, firstDay: Long?, stateOf: (Long) -> StreakDay): ReviewStreak {
    val todayState = stateOf(today)
    if (firstDay == null || firstDay > today) return ReviewStreak(today = todayState)
    var streak = 0
    var best = 0
    var freezes = StreakStartFreezes
    var sinceFreeze = 0
    for (day in firstDay..today) {
        val state = if (day == today) todayState else stateOf(day)
        when {
            state == StreakDay.Met -> {
                streak++
                best = maxOf(best, streak)
                sinceFreeze++
                if (sinceFreeze >= StreakFreezeEvery) {
                    sinceFreeze = 0
                    if (freezes < StreakMaxFreezes) freezes++
                }
            }
            state == StreakDay.Rest || day == today -> Unit
            streak > 0 && freezes > 0 -> freezes--
            streak > 0 -> {
                streak = 0
                sinceFreeze = 0
            }
        }
    }
    return ReviewStreak(
        current = streak,
        best = best,
        freezes = freezes,
        nextFreezeIn = if (freezes >= StreakMaxFreezes) null else StreakFreezeEvery - sinceFreeze,
        today = todayState,
        todayDone = todayState == StreakDay.Met,
    )
}
