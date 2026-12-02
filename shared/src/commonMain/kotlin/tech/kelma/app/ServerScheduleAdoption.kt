package tech.kelma.app

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * A due date only KelmaSync can compute. RWKV runs on the server, never on a device: the app replays its
 * fallback FSRS locally (instant, offline), and takes the server's date for a card once the server has
 * projected exactly the history the device knows. A card answered since the last sync keeps the interim
 * FSRS date until the next sync brings the server's answer.
 */
internal data class ServerSchedule(
    val throughReviewId: Long,
    val dueAtMillis: Long,
    val phase: ReviewPhase,
    val scheduledDays: Int,
)

/** Algorithms whose dates come from KelmaSync, not from a device scheduler. */
internal val ServerOnlyAlgorithms = setOf("rwkv")

/** Whether the account schedules with a server-only model, so cards take KelmaSync's dates. */
internal val CloudSchedulerProfile.usesServerDates: Boolean
    get() = effectiveAccountAlgorithm in ServerOnlyAlgorithms

/** The server's date for this card, when it was produced by a server-only model that is ready. */
internal fun SyncCard.serverOnlySchedule(): ServerSchedule? {
    val meta = scheduling["_kelma_fsrs"] as? JsonObject ?: return null
    if (meta.text("algorithm") !in ServerOnlyAlgorithms || meta.text("rwkv_status") != "ready") return null
    val through = meta.number("through_review_id")?.takeIf { it > 0L } ?: return null
    val dueAt = meta.number("due_at_millis")?.takeIf { it > 0L } ?: return null
    val type = (scheduling["type"] as? JsonPrimitive)?.intOrNull
    val interval = (scheduling["ivl"] as? JsonPrimitive)?.intOrNull ?: 0
    val phase = when (type) {
        2 -> ReviewPhase.Review
        3 -> ReviewPhase.Relearning
        else -> ReviewPhase.Learning
    }
    return ServerSchedule(through, dueAt, phase, if (phase == ReviewPhase.Review) interval.coerceAtLeast(1) else 0)
}

/**
 * [this] replayed locally, with the server's date when [server] covers exactly the replayed history
 * ([latestReviewId]). Memory state (stability, difficulty) stays the local replay's: it drives the
 * interim intervals shown on the answer buttons.
 */
internal fun LocalCardSchedule.adopting(server: ServerSchedule?, latestReviewId: Long): LocalCardSchedule {
    if (server == null || server.throughReviewId != latestReviewId) return this
    return copy(
        phase = server.phase,
        dueAtMillis = server.dueAtMillis,
        scheduledDays = server.scheduledDays,
        step = null,
    )
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
