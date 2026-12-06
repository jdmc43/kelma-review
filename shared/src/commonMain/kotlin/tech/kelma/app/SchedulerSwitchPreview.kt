package tech.kelma.app

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Most days KelmaSync spreads newly due cards over (`spread_days`). */
internal const val MaxSchedulerSpreadDays = 60

/**
 * What switching the account scheduler would do to studied cards' due dates,
 * computed on this device by replaying every card's history under the
 * current and the candidate settings (KelmaSync computes the same preview
 * server-side for kelma.tech).
 */
data class SchedulerSwitchPreview(
    val cardCount: Int = 0,
    /** Cards whose due date moves at least a day earlier or later. */
    val earlier: Int = 0,
    val later: Int = 0,
    val unchanged: Int = 0,
    val medianEarlierDays: Double = 0.0,
    val medianLaterDays: Double = 0.0,
    /** Cards due within the next 24 hours, before and after the switch. */
    val dueNowBefore: Int = 0,
    val dueNowAfter: Int = 0,
    /** Cards due now as the deck list counts them (learning ahead included), before and after the switch. */
    val dueBefore: Int = 0,
    val dueAfter: Int = 0,
    /** Cards in learning or relearning (a delay under a day), before and after the switch. */
    val learningBefore: Int = 0,
    val learningAfter: Int = 0,
    /** Days to spread the extra due-now cards at the recent pace (0 when nothing needs spreading). */
    val suggestedSpreadDays: Int = 0,
) {
    val headline: String
        get() = if (cardCount == 0) {
            "No studied cards would change."
        } else {
            "${cards(earlier)} ${if (earlier == 1) "moves" else "move"} earlier, ${groupedCount(later)} later; " +
                "${groupedCount(unchanged)} stay within a day."
        }

    val details: List<String>
        get() = buildList {
            if (cardCount == 0) return@buildList
            if (earlier > 0) add("Typical move earlier: ${formatDays(medianEarlierDays)} days.")
            if (later > 0) add("Typical move later: ${formatDays(medianLaterDays)} days.")
            add(countChange("Due now", dueBefore, dueAfter))
            if (learningBefore > 0 || learningAfter > 0) {
                add(
                    countChange("In learning or relearning", learningBefore, learningAfter, ofCards = true) +
                        if (learningAfter > learningBefore) " Learning cards aren't held back by daily limits." else "",
                )
            }
            add(countChange("Due in the next 24 hours", dueNowBefore, dueNowAfter))
        }
}

/**
 * A studied card under one setting: its due time, whether it is in (re)learning, and whether the deck list counts
 * it as due now (study-day aligned, learning ahead included: [isLearnAhead]).
 */
internal data class SwitchSchedule(val dueAtMillis: Long, val learning: Boolean, val dueNow: Boolean)

internal fun LocalCardSchedule.switchSchedule(nowMillis: Long, policy: AccountStudyDayPolicy): SwitchSchedule {
    val aligned = alignedToStudyDay(policy)
    return SwitchSchedule(
        dueAtMillis = dueAtMillis,
        learning = phase != ReviewPhase.Review,
        dueNow = aligned.dueAtMillis <= nowMillis || aligned.isLearnAhead(aligned.dueAtMillis, nowMillis, policy),
    )
}

private fun cards(count: Int) = "${groupedCount(count)} ${if (count == 1) "card" else "cards"}"

/** "Due now: 1,234 → 1,703 (+469)." or "Due now: 1,234, unchanged." (kelma.tech words it the same). */
private fun countChange(label: String, before: Int, after: Int, ofCards: Boolean = false): String {
    val change = after - before
    val count: (Int) -> String = if (ofCards) ::cards else ::groupedCount
    return if (change == 0) {
        "$label: ${count(before)}, unchanged."
    } else {
        val sign = if (change > 0) "+" else "−"
        "$label: ${groupedCount(before)} → ${count(after)} ($sign${groupedCount(abs(change))})."
    }
}

private fun formatDays(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else ((value * 10).roundToInt() / 10.0).toString()

/** Summarizes each card's (before, after) schedule exactly like KelmaSync's preview. */
internal fun summarizeSchedulerSwitch(
    moves: List<Pair<SwitchSchedule, SwitchSchedule>>,
    nowMillis: Long,
    recentReviews: Int,
): SchedulerSwitchPreview {
    val horizon = nowMillis + MillisPerDay
    val earlierDays = mutableListOf<Double>()
    val laterDays = mutableListOf<Double>()
    var unchanged = 0
    moves.forEach { (before, after) ->
        val shift = (after.dueAtMillis - before.dueAtMillis).toDouble() / MillisPerDay
        when {
            shift <= -1.0 -> earlierDays += abs(shift)
            shift >= 1.0 -> laterDays += shift
            else -> unchanged++
        }
    }
    val dueNowBefore = moves.count { it.first.dueAtMillis <= horizon }
    val dueNowAfter = moves.count { it.second.dueAtMillis <= horizon }
    val extra = dueNowAfter - dueNowBefore
    val pace = max(recentReviews / 30.0, 20.0)
    return SchedulerSwitchPreview(
        cardCount = moves.size,
        earlier = earlierDays.size,
        later = laterDays.size,
        unchanged = unchanged,
        medianEarlierDays = median(earlierDays),
        medianLaterDays = median(laterDays),
        dueNowBefore = dueNowBefore,
        dueNowAfter = dueNowAfter,
        dueBefore = moves.count { it.first.dueNow },
        dueAfter = moves.count { it.second.dueNow },
        learningBefore = moves.count { it.first.learning },
        learningAfter = moves.count { it.second.learning },
        suggestedSpreadDays = if (extra > 0) min(ceil(extra / pace).toInt(), MaxSchedulerSpreadDays) else 0,
    )
}

private fun median(values: List<Double>): Double {
    if (values.isEmpty()) return 0.0
    val sorted = values.sorted()
    val middle = sorted.size / 2
    val value = if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2 else sorted[middle]
    return (value * 10).roundToInt() / 10.0
}
