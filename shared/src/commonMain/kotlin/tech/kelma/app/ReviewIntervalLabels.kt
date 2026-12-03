package tech.kelma.app

/** The interval a rating button shows (and Card Info lists): seconds to years, as Anki labels them. */
internal fun formatReviewInterval(schedule: LocalCardSchedule, reviewedAtMillis: Long): String {
    val intervalMillis = (schedule.dueAtMillis - reviewedAtMillis).coerceAtLeast(1_000L)
    val seconds = (intervalMillis + 999L) / 1_000L
    if (seconds < 60L) return "${seconds}s"
    if (seconds < 3_600L) return "${(seconds + 59L) / 60L}m"
    if (seconds < 86_400L) return "${(seconds + 3_599L) / 3_600L}h"

    val days = schedule.scheduledDays.takeIf { it > 0 }
        ?: ((seconds + 86_399L) / 86_400L).toInt()
    if (days < 30) return "${days}d"
    if (days < 365) return formatTenths((days * 10 + 15) / 30, "mo")
    return formatTenths((days * 10 + 182) / 365, "y")
}

private fun formatTenths(value: Int, suffix: String): String =
    if (value % 10 == 0) "${value / 10}$suffix" else "${value / 10}.${value % 10}$suffix"
