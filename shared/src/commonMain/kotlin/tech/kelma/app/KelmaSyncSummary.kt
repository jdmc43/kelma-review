package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The green "KelmaSync: N cards · X GB" line on the deck list. The Kelma add-on for Anki computes the
 * same line from its own collection (src/kelma/sync_summary.py), and both must agree for the same synced
 * state. Both repos test it against the same fixture (kelma-sync-summary-cases.json), so a change here
 * must also be made there.
 *
 * Everything is local, from the state of the last completed sync:
 * - cards: cards on this device that the server listed at the last sync;
 * - waiting: cards on this device that the server did not list (not uploaded yet);
 * - bytes: media files the server listed and this device holds, plus the UTF-8 bytes of the fields and
 *   tags of this device's notes that the server listed.
 * Sizes are binary (1 GB = 1024³ bytes), like the account quota (5 GB free).
 */

/** The deck-list summary of the KelmaSync data held on this device. */
data class KelmaSyncSummary(
    val syncedCards: Int,
    val waitingCards: Int,
    val syncedBytes: Long,
)

/** What the summary line can show while signed in. */
sealed interface KelmaSyncSummaryState {
    data object Loading : KelmaSyncSummaryState
    data object NotSyncedYet : KelmaSyncSummaryState
    data class Ready(val summary: KelmaSyncSummary) : KelmaSyncSummaryState
}

/**
 * Summarizes [synced] (the server's state at the last sync, media limited to downloaded files) against
 * [local] (what this device shows: synced content plus local additions, minus local deletions).
 */
fun kelmaSyncSummary(synced: SyncedCollection, local: SyncedCollection): KelmaSyncSummaryState {
    if (synced.serverTime == null) return KelmaSyncSummaryState.NotSyncedYet
    val syncedCards = local.cards.keys.count(synced.cards::containsKey)
    val noteBytes = local.notes.values.sumOf { note ->
        if (note.guid in synced.notes) note.contentBytes() else 0L
    }
    return KelmaSyncSummaryState.Ready(
        KelmaSyncSummary(
            syncedCards = syncedCards,
            waitingCards = local.cards.size - syncedCards,
            syncedBytes = synced.media.values.sumOf(SyncMediaFile::sizeBytes) + noteBytes,
        ),
    )
}

/** Computes the summary off the main thread; keeps the last value while a newer one is computed. */
@Composable
fun rememberKelmaSyncSummary(synced: SyncedCollection, local: SyncedCollection): State<KelmaSyncSummaryState> =
    produceState<KelmaSyncSummaryState>(
        KelmaSyncSummaryState.Loading,
        ProjectionIdentity(synced),
        ProjectionIdentity(local),
    ) {
        value = withContext(Dispatchers.Default) { kelmaSyncSummary(synced, local) }
    }

/** The signed-in summary line, identical to the add-on's for the same state. */
fun kelmaSyncSummaryLine(state: KelmaSyncSummaryState): String = when (state) {
    KelmaSyncSummaryState.Loading -> "KelmaSync: …"
    KelmaSyncSummaryState.NotSyncedYet -> "KelmaSync: not synced yet"
    is KelmaSyncSummaryState.Ready -> buildString {
        val summary = state.summary
        append("KelmaSync: ")
        append(formatGroupedCount(summary.syncedCards.toLong()))
        append(if (summary.syncedCards == 1) " card · " else " cards · ")
        append(formatKelmaSyncSize(summary.syncedBytes))
        if (summary.waitingCards > 0) {
            append(" · ")
            append(formatGroupedCount(summary.waitingCards.toLong()))
            append(" waiting to sync")
        }
    }
}

private val SizeUnits = listOf("KB" to 0, "MB" to 1, "GB" to 2)

/**
 * Binary sizes: whole KB, MB with one decimal, GB with two, rounded half up in integer arithmetic so
 * every platform (and the add-on) prints the same text. A value that rounds up to 1024 of a unit is
 * shown in the next unit.
 */
fun formatKelmaSyncSize(bytes: Long): String {
    if (bytes < 1024) return "${bytes.coerceAtLeast(0)} B"
    var index = 0
    var unitBytes = 1024L
    while (index < SizeUnits.lastIndex && bytes >= unitBytes * 1024) {
        index++
        unitBytes *= 1024
    }
    while (true) {
        val decimals = SizeUnits[index].second
        val scale = pow10(decimals)
        val scaled = (bytes * scale * 2 + unitBytes) / (unitBytes * 2)
        if (scaled >= 1024 * scale && index < SizeUnits.lastIndex) {
            index++
            unitBytes *= 1024
            continue
        }
        val whole = scaled / scale
        val fraction = (scaled % scale).toString().padStart(decimals, '0')
        val number = if (decimals == 0) "$whole" else "$whole.$fraction"
        return "$number ${SizeUnits[index].first}"
    }
}

private fun pow10(exponent: Int): Long = (1..exponent).fold(1L) { value, _ -> value * 10 }

internal fun formatGroupedCount(value: Long): String {
    val digits = value.coerceAtLeast(0).toString()
    return digits.reversed().chunked(3).joinToString(",").reversed()
}

private fun SyncNote.contentBytes(): Long = fields.sumOf(::utf8Length) + tags.sumOf(::utf8Length)

/** UTF-8 encoded length without allocating; a lone surrogate counts as U+FFFD (3 bytes). */
internal fun utf8Length(text: String): Long {
    var total = 0L
    var index = 0
    while (index < text.length) {
        val char = text[index]
        total += when {
            char.code < 0x80 -> 1
            char.code < 0x800 -> 2
            char.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate() -> {
                index++
                4
            }
            else -> 3
        }
        index++
    }
    return total
}
