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
    /** Days to spread the extra due-now cards at the recent pace (0 when nothing needs spreading). */
    val suggestedSpreadDays: Int = 0,
) {
    val headline: String
        get() = if (cardCount == 0) {
            "No studied cards would change."
        } else {
            "${cards(earlier)} ${if (earlier == 1) "moves" else "move"} earlier, $later later; " +
                "$unchanged stay within a day."
        }

    val details: List<String>
        get() = buildList {
            if (earlier > 0) add("Typical move earlier: ${formatDays(medianEarlierDays)} days.")
            if (later > 0) add("Typical move later: ${formatDays(medianLaterDays)} days.")
            if (cardCount > 0) {
                val change = dueNowAfter - dueNowBefore
                add(
                    if (change == 0) {
                        "Due in the next 24 hours: $dueNowBefore, unchanged."
                    } else {
                        "Due in the next 24 hours: $dueNowBefore → $dueNowAfter (${if (change > 0) "+" else ""}$change)."
                    },
                )
            }
        }
}

private fun cards(count: Int) = "$count ${if (count == 1) "card" else "cards"}"

private fun formatDays(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else ((value * 10).roundToInt() / 10.0).toString()

/** Summarizes (due before, due after) pairs exactly like KelmaSync's preview. */
internal fun summarizeSchedulerSwitch(
    moves: List<Pair<Long, Long>>,
    nowMillis: Long,
    recentReviews: Int,
): SchedulerSwitchPreview {
    val horizon = nowMillis + MillisPerDay
    val earlierDays = mutableListOf<Double>()
    val laterDays = mutableListOf<Double>()
    var unchanged = 0
    moves.forEach { (before, after) ->
        val shift = (after - before).toDouble() / MillisPerDay
        when {
            shift <= -1.0 -> earlierDays += abs(shift)
            shift >= 1.0 -> laterDays += shift
            else -> unchanged++
        }
    }
    val dueBefore = moves.count { it.first <= horizon }
    val dueAfter = moves.count { it.second <= horizon }
    val extra = dueAfter - dueBefore
    val pace = max(recentReviews / 30.0, 20.0)
    return SchedulerSwitchPreview(
        cardCount = moves.size,
        earlier = earlierDays.size,
        later = laterDays.size,
        unchanged = unchanged,
        medianEarlierDays = median(earlierDays),
        medianLaterDays = median(laterDays),
        dueNowBefore = dueBefore,
        dueNowAfter = dueAfter,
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
