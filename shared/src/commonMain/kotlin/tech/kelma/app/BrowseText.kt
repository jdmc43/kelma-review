package tech.kelma.app

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/*
 * What the card browser says, in words a person uses: when a card comes back ("Tomorrow", "In 5 days"), when it was
 * added ("Yesterday", "Dec 8"), its deck's own name, and how many cards there are. Dates are the device's local ones.
 */

/** When a card comes back: "In 10 min", "Today", "Tomorrow", "In 5 days", "Jan 6", "Mar 3, 2027", "2 days overdue". */
internal fun browseDueLabel(
    dueMillis: Long,
    nowMillis: Long,
    zone: TimeZone = TimeZone.currentSystemDefault(),
): String {
    val days = localDate(nowMillis, zone).daysUntil(localDate(dueMillis, zone))
    val minutes = (dueMillis - nowMillis) / 60_000
    return when {
        days < -1 -> "${-days} days overdue"
        days == -1 -> "1 day overdue"
        dueMillis <= nowMillis -> "Due now"
        days == 0 && minutes < 60 -> "In ${minutes.coerceAtLeast(1)} min"
        days == 0 -> "Today"
        days == 1 -> "Tomorrow"
        days < 7 -> "In $days days"
        else -> shortDate(localDate(dueMillis, zone), localDate(nowMillis, zone))
    }
}

/** A card's status where no state column shows it: "Suspended", when it comes back, or "New". */
internal fun browseWhenLabel(row: BrowseCardRow, nowMillis: Long): String {
    val due = row.dueMillis
    return when {
        row.state == BrowseCardState.Suspended -> BrowseCardState.Suspended.label
        due != null -> browseDueLabel(due, nowMillis)
        else -> row.state.label
    }
}

/** Whether [browseDueLabel] says the card is waiting for the learner now. */
internal fun browseIsDue(dueMillis: Long?, nowMillis: Long): Boolean = dueMillis != null && dueMillis <= nowMillis

/** When something happened: "Today", "Yesterday", "Dec 8", "Oct 3, 2025". */
internal fun browseDayLabel(millis: Long, nowMillis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): String {
    val date = localDate(millis, zone)
    val today = localDate(nowMillis, zone)
    return when (date.daysUntil(today)) {
        0 -> "Today"
        1 -> "Yesterday"
        else -> shortDate(date, today)
    }
}

/** The full date, for the card's details: "Thu, Dec 3, 2026". */
internal fun browseFullDate(millis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): String {
    val date = localDate(millis, zone)
    return "${WeekDays[date.dayOfWeek.ordinal]}, ${MonthNames[date.month.ordinal]} ${date.day}, ${date.year}"
}

/** A `created:YYYY-MM-DD` filter's day as the browser shows it: "Dec 11" this year, "Dec 11, 2025" before. */
internal fun browseFilterDayLabel(isoDate: String, nowMillis: Long, zone: TimeZone = TimeZone.currentSystemDefault()) =
    runCatching { shortDate(LocalDate.parse(isoDate), localDate(nowMillis, zone)) }.getOrDefault(isoDate)

/** A card face on one line, as the browser's rows show it: readable maths, its lines joined with " · ". */
internal fun browsePreview(text: String): String =
    text.withReadableMath().lines().map(String::trim).filter(String::isNotEmpty).joinToString(" · ")

/** "1 card", "96 cards". */
internal fun browseCardCount(count: Int): String = if (count == 1) "1 card" else "$count cards"

/** A deck's own name, without its parents: "World Capitals" for "Geography::World Capitals". */
internal fun deckLeafName(deck: String): String = deck.substringAfterLast("::").ifBlank { deck }

/** A deck's path as people read it: "Geography › World Capitals". */
internal fun deckTrail(deck: String): String = deck.split("::").joinToString(" › ")

/** How deep a deck sits under its parents (0 for a top-level deck). */
internal fun deckDepth(deck: String): Int = deck.split("::").size - 1

private fun localDate(millis: Long, zone: TimeZone): LocalDate =
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone).date

private fun shortDate(date: LocalDate, today: LocalDate): String {
    val day = "${MonthNames[date.month.ordinal]} ${date.day}"
    return if (date.year == today.year) day else "$day, ${date.year}"
}

private val MonthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val WeekDays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
