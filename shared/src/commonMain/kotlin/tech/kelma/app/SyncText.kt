package tech.kelma.app

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Where sync stands, read from the log: what the page's status card says. */
internal enum class SyncState { Off, Syncing, UpToDate, Failed, Ready }

internal data class SyncStatus(val state: SyncState, val headline: String, val detail: String)

/**
 * The status card's words. A sync ends with a COMPLETE (Success) or FAILED (Error) entry; the newer of the two says
 * how the last one went. [nowMillis] makes "today at 2:32 PM" relative.
 */
internal fun syncStatus(
    entries: List<SyncLogEntry>,
    signedIn: Boolean,
    syncing: Boolean,
    nowMillis: Long,
    zone: TimeZone = TimeZone.currentSystemDefault(),
): SyncStatus {
    val completed = entries.filter { it.phase == "COMPLETE" }.maxByOrNull(SyncLogEntry::occurredAtMillis)
    val failed = entries.filter { it.level == SyncLogLevel.Error }.maxByOrNull(SyncLogEntry::occurredAtMillis)
    return when {
        !signedIn -> SyncStatus(
            SyncState.Off,
            "Sync isn't on",
            "Sign in to keep your cards, reviews and progress the same on your phone, your computer and kelma.tech.",
        )
        syncing -> SyncStatus(
            SyncState.Syncing,
            "Syncing…",
            entries.maxByOrNull(SyncLogEntry::occurredAtMillis)?.message ?: "Getting ready",
        )
        failed != null && (completed == null || failed.occurredAtMillis > completed.occurredAtMillis) -> SyncStatus(
            SyncState.Failed,
            "The last sync didn't finish",
            "${failed.message.ifBlank { "Something went wrong." }} · " +
                syncMoment(failed.occurredAtMillis, nowMillis, zone),
        )
        completed != null -> SyncStatus(
            SyncState.UpToDate,
            "Up to date",
            "Last synced ${syncMoment(completed.occurredAtMillis, nowMillis, zone)}",
        )
        else -> SyncStatus(SyncState.Ready, "Ready to sync", "Sync now to bring this device up to date.")
    }
}

/** "today at 2:32 PM", "yesterday at 9:05 AM", "Dec 9 at 6:40 PM". */
internal fun syncMoment(millis: Long, nowMillis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): String {
    val day = browseDayLabel(millis, nowMillis, zone).let {
        if (it == "Today" || it == "Yesterday") it.lowercase() else it
    }
    return "$day at ${clockTime(millis, zone)}"
}

/** A time of day as people say it: "2:32 PM". */
internal fun clockTime(millis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): String {
    val time = Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone)
    val hour = time.hour % 12
    val minutes = time.minute.toString().padStart(2, '0')
    return "${if (hour == 0) 12 else hour}:$minutes ${if (time.hour < 12) "AM" else "PM"}"
}

/** A log entry's step in words: "Upload", "Download", "This device". */
internal fun syncPhaseLabel(phase: String): String = when (phase.uppercase()) {
    "PREFLIGHT" -> "Download"
    "LOCAL" -> "This device"
    "OUTBOX" -> "Changes"
    "COMPLETE" -> "Done"
    "AUTH" -> "Sign-in"
    "SCHEDULER PROFILE" -> "Scheduler"
    else -> phase.lowercase().replaceFirstChar(Char::uppercaseChar)
}
