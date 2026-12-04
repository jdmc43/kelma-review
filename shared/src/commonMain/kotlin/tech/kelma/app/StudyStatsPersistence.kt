package tech.kelma.app

import kotlinx.datetime.toLocalDateTime
import tech.kelma.db.KelmaQueries
import kotlin.time.Instant

internal fun loadStudyStatsReviews(
    queries: KelmaQueries,
    studyDayPolicy: AccountStudyDayPolicy,
    deckNameOverrides: Map<String, String?> = emptyMap(),
): List<StudyStatsReview> {
    val allConfirmedIds = queries.selectSyncReviewIds().executeAsList().toSet()
    val confirmed = queries.selectActiveReviews {
            reviewId, _, _, _, deckName, ease, _, lastInterval, _, takenMillis, reviewKind, _, _ ->
        syncedStudyStatsReview(reviewId, ease, takenMillis, deckName, reviewKind, lastInterval, studyDayPolicy)
    }.executeAsList()
        .filter { it.rating in 1..4 }
        .withDeckOverrides(deckNameOverrides)
    val confirmedIds = allConfirmedIds
    val pending = queries.selectAllLocalReviewEvents {
            _, _, _, _, deckName, rating, reviewedAt, _, duration, _, _, wasNew, reviewId, _, _ ->
        StudyStatsReview(
            reviewId = reviewId,
            rating = Rating.valueOf(rating).ordinal + 1,
            durationMillis = duration.coerceAtLeast(0),
            epochDay = studyDayAt(reviewedAt, studyDayPolicy),
            deckName = deckName,
            // Not yet uploaded: only whether the card was new is known here.
            kind = if (wasNew != 0L) ReviewKind.Learn else ReviewKind.Review,
            hourOfDay = localHour(reviewedAt, studyDayPolicy),
        )
    }.executeAsList()
        .filter { it.rating in 1..4 && it.reviewId !in confirmedIds }
        .withDeckOverrides(deckNameOverrides)
    return (confirmed + pending).sortedWith(
        compareBy<StudyStatsReview>(StudyStatsReview::reviewId).thenBy(StudyStatsReview::rating),
    )
}

/** A synchronized review as the stats count it (the web review maps its replica's reviews the same way). */
internal fun syncedStudyStatsReview(
    reviewId: Long,
    ease: Long,
    takenMillis: Long,
    deckName: String,
    reviewKind: Long,
    lastInterval: Long,
    studyDayPolicy: AccountStudyDayPolicy,
) = StudyStatsReview(
    reviewId = reviewId,
    rating = ease.toInt(),
    durationMillis = takenMillis.coerceAtLeast(0),
    epochDay = studyDayAt(reviewId, studyDayPolicy),
    deckName = deckName,
    kind = reviewKind.toInt(),
    // Positive intervals are days; negative ones are learning steps in seconds.
    lastIntervalDays = lastInterval.coerceAtLeast(0).toInt(),
    hourOfDay = localHour(reviewId, studyDayPolicy),
)

private fun List<StudyStatsReview>.withDeckOverrides(
    overrides: Map<String, String?>,
): List<StudyStatsReview> {
    if (overrides.isEmpty()) return this
    return map { review ->
        review.copy(deckName = review.deckName.remapDownloadedDeckName(overrides) ?: review.deckName)
    }
}

private fun localHour(epochMillis: Long, policy: AccountStudyDayPolicy): Int =
    Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(policy.resolvedZone()).hour
