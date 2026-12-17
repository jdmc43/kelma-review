package tech.kelma.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import tech.kelma.db.KelmaQueries

internal data class ScheduleProjectionChanges(
    val portableIdentities: Set<String>,
    val cardIds: Set<Long>,
) {
    val isEmpty: Boolean
        get() = portableIdentities.isEmpty() && cardIds.isEmpty()

    /** Whether a review row can belong to one of the changed cards (a superset; the rebuild re-checks). */
    fun mayInclude(noteGuid: String, cardOrd: Int, sourceCardId: Long): Boolean =
        portableIdentity(noteGuid, cardOrd) in portableIdentities || sourceCardId in cardIds

    companion object {
        fun of(cards: Collection<SyncCard>) = ScheduleProjectionChanges(
            portableIdentities = cards.mapTo(mutableSetOf()) { it.portableIdentity() },
            cardIds = cards.mapTo(mutableSetOf(), SyncCard::cardId),
        )
    }
}

internal fun SyncedCollection.scheduleProjectionChanges(
    next: SyncedCollection,
): ScheduleProjectionChanges {
    val identities = mutableSetOf<String>()
    val cardIds = mutableSetOf<Long>()

    fun addCard(card: SyncCard?) {
        if (card == null) return
        identities += card.portableIdentity()
        cardIds += card.cardId
    }

    fun addReview(collection: SyncedCollection, review: SyncReview?) {
        if (review == null) return
        collection.portableIdentity(review)?.let(identities::add)
    }

    cards.forEach { (cardId, card) ->
        val replacement = next.cards[cardId]
        if (replacement != card) {
            addCard(card)
            addCard(replacement)
        }
    }
    next.cards.forEach { (cardId, card) ->
        if (cardId !in cards) addCard(card)
    }
    reviews.forEach { (reviewId, review) ->
        val replacement = next.reviews[reviewId]
        if (replacement != review) {
            addReview(this, review)
            addReview(next, replacement)
        }
    }
    next.reviews.forEach { (reviewId, review) ->
        if (reviewId !in reviews) addReview(next, review)
    }
    reviewRetractions.forEach { (reviewId, retraction) ->
        if (next.reviewRetractions[reviewId] != retraction) {
            addReview(this, reviews[reviewId])
            addReview(next, next.reviews[reviewId])
        }
    }
    next.reviewRetractions.forEach { (reviewId, retraction) ->
        if (reviewRetractions[reviewId] != retraction) {
            addReview(this, reviews[reviewId])
            addReview(next, next.reviews[reviewId])
        }
    }
    return ScheduleProjectionChanges(identities, cardIds)
}

/** Rebuilds device-local scheduling state exclusively from immutable review history. */
internal class LocalScheduleProjection(
    private val queries: KelmaQueries,
    private val json: Json,
    private val scheduler: SchedulingEngine,
) {
    fun rebuild() {
        val localContent = loadLocalContentSnapshot(queries, json)
        val collection = loadDownloadedCollection(queries, json).withLocalContent(localContent)
        rebuild(collection, localContent, changes = null)
    }

    fun rebuild(
        downloaded: SyncedCollection,
        changes: ScheduleProjectionChanges?,
    ) {
        if (changes?.isEmpty == true) return
        val localContent = loadLocalContentSnapshot(queries, json)
        rebuild(downloaded.withLocalContent(localContent), localContent, changes)
    }

    private fun rebuild(
        collection: SyncedCollection,
        localContent: LocalContentSnapshot,
        changes: ScheduleProjectionChanges?,
    ) {
        val targetIdentities = changes?.portableIdentities
        val cardsByIdentity = collection.cards.values.associateBy { it.portableIdentity() }
        val accountOptions = activeAccountOptions()
        val studyDayPolicy = loadStudyDayPolicy(queries, json)
        val serverDates = cloudProfile()?.usesServerDates == true
        val eventsByCard = collectEvents(collection, targetIdentities)

        if (changes == null) {
            queries.clearLocalSchedules()
        } else {
            val currentTargetCardIds = targetIdentities.orEmpty().mapNotNullTo(mutableSetOf()) {
                cardsByIdentity[it]?.cardId
            }
            (changes.cardIds + currentTargetCardIds).forEach(queries::deleteLocalSchedule)
        }
        eventsByCard.forEach { (cardId, events) ->
            val source = collection.cards[cardId] ?: return@forEach
            val card = source.copy(scheduling = JsonObject(emptyMap()))
            val options = localContent.deckOptions[card.deckName]?.withSwitchOf(accountOptions) ?: accountOptions
            val ordered = events.sortedBy(ProjectionReview::reviewId)
            var schedule: LocalCardSchedule? = null
            ordered.forEach { event ->
                if (event.reviewId > 0L) {
                    schedule = scheduler.review(
                        card = card,
                        previous = schedule,
                        rating = event.rating,
                        reviewedAtMillis = event.reviewedAtMillis,
                        serverLastReviewAtMillis = null,
                        options = options,
                    ).alignedToStudyDay(studyDayPolicy).copy(lastRating = event.rating)
                }
            }
            val server = if (serverDates) source.serverOnlySchedule() else null
            schedule?.adopting(server, ordered.last().reviewId)?.alignedToStudyDay(studyDayPolicy)?.let(::upsert)
        }
    }

    private fun cloudProfile(): CloudSchedulerProfile? =
        queries.selectCloudSchedulerProfile { cloudJson, projectionsJson -> cloudJson to projectionsJson }
            .executeAsOneOrNull()?.first
            ?.let { runCatching { json.decodeFromString<CloudSchedulerProfile>(it) }.getOrNull() }

    /** The account profile's options, carrying its FSRS-7 switch time (policy v2) for replays. */
    private fun activeAccountOptions(): DeckOptions {
        val settings = queries.selectActiveLocalSchedulerProfile { _, settingsJson, _ ->
            json.decodeFromString<SchedulerProfileSettings>(settingsJson).validated()
        }.executeAsOneOrNull() ?: return DeckOptions()
        val cloud = cloudProfile()
        return settings.asDeckOptions().copy(
            fsrs7SwitchedAtMillis = fsrs7SwitchedAtMillis(settings, cloud),
            fuzzSinceMillis = fuzzingSinceMillis(settings, cloud),
            spacedRetriesSinceMillis = spacedRetriesSinceMillis(settings, cloud),
        )
    }

    /** Each card's replayable reviews: confirmed and pending, after resets, without retractions. */
    private fun collectEvents(
        collection: SyncedCollection,
        targetIdentities: Set<String>?,
    ): Map<Long, List<ProjectionReview>> {
        val cardsByIdentity = collection.cards.values.associateBy { it.portableIdentity() }
        val localResetThroughByIdentity = queries.selectLocalCardResets {
                noteGuid, cardOrd, _, resetThrough, _, _ ->
            portableIdentity(noteGuid, cardOrd.toInt()) to resetThrough
        }.executeAsList().toMap()
        val resetThroughByIdentity = collection.cards.values.associate { card ->
            card.portableIdentity() to maxOf(
                card.scheduleResetThroughReviewId,
                localResetThroughByIdentity[card.portableIdentity()] ?: 0L,
            )
        }
        val confirmedIds = collection.reviews.keys
        val retractedReviewIds = collection.reviewRetractions.keys +
            queries.selectLocalReviewRetractions { reviewId, _, _, _ -> reviewId }.executeAsList()
        val eventsByCard = mutableMapOf<Long, MutableList<ProjectionReview>>()
        val localEvents = queries.selectAllLocalReviewEvents {
                _, cardId, noteGuid, cardOrd, _, rating, reviewedAt, _, _, _, _, _, reviewId, _, _ ->
            LocalProjectionReview(
                cardId = cardId,
                noteGuid = noteGuid,
                cardOrd = cardOrd.toInt(),
                reviewId = reviewId.takeIf { it > 0L } ?: reviewedAt,
                reviewedAtMillis = reviewedAt,
                rating = Rating.entries.firstOrNull { it.name == rating },
            )
        }.executeAsList()
        val localReviewedAtByReviewId = localEvents.associate { it.reviewId to it.reviewedAtMillis }

        collection.reviews.values.forEach { review ->
            if (review.reviewId in retractedReviewIds) return@forEach
            val card = cardsByIdentity[portableIdentity(review.noteGuid, review.cardOrd)]
                ?: collection.cards[review.sourceCardId]
                ?: return@forEach
            if (targetIdentities != null && card.portableIdentity() !in targetIdentities) return@forEach
            val rating = Rating.entries.getOrNull(review.ease - 1) ?: return@forEach
            val resetThrough = resetThroughByIdentity[card.portableIdentity()] ?: Long.MIN_VALUE
            if (review.reviewId <= resetThrough) return@forEach
            eventsByCard.getOrPut(card.cardId, ::mutableListOf) += ProjectionReview(
                reviewId = review.reviewId,
                reviewedAtMillis = localReviewedAtByReviewId[review.reviewId] ?: review.reviewId,
                rating = rating,
            )
        }
        localEvents.forEach { event ->
            val card = cardsByIdentity[portableIdentity(event.noteGuid, event.cardOrd)]
                ?: collection.cards[event.cardId]
                ?: return@forEach
            if (targetIdentities != null && card.portableIdentity() !in targetIdentities) return@forEach
            val resetThrough = resetThroughByIdentity[card.portableIdentity()] ?: Long.MIN_VALUE
            if (event.reviewId !in confirmedIds && event.reviewId !in retractedReviewIds &&
                event.rating != null && event.reviewId > resetThrough) {
                eventsByCard.getOrPut(card.cardId, ::mutableListOf) += ProjectionReview(
                    reviewId = event.reviewId,
                    reviewedAtMillis = event.reviewedAtMillis,
                    rating = event.rating,
                )
            }
        }

        return eventsByCard
    }

    /**
     * How switching the account profile to [candidate] would move every studied
     * card's due date and phase, by replaying each card's history under both. Read-only.
     */
    fun previewSwitch(candidate: DeckOptions, nowMillis: Long): SchedulerSwitchPreview {
        val localContent = loadLocalContentSnapshot(queries, json)
        val collection = loadDownloadedCollection(queries, json).withLocalContent(localContent)
        val current = activeAccountOptions()
        // A switch to FSRS-7 would start now; staying on FSRS-7 keeps the account's switch time.
        val next = candidate.copy(
            fsrs7SwitchedAtMillis = (current.fsrs7SwitchedAtMillis ?: nowMillis)
                .takeIf { candidate.effectiveSchedulerAlgorithm == SchedulerAlgorithm.Fsrs7 },
            fuzzSinceMillis = current.fuzzSinceMillis.takeIf {
                candidate.effectiveSchedulerAlgorithm == SchedulerAlgorithm.Fsrs7
            },
            spacedRetriesSinceMillis = current.spacedRetriesSinceMillis.takeIf {
                candidate.effectiveSchedulerAlgorithm == SchedulerAlgorithm.Fsrs7
            },
        )
        val eventsByCard = collectEvents(collection, targetIdentities = null)
        val studyDayPolicy = loadStudyDayPolicy(queries, json)
        fun scheduleUnder(card: SyncCard, events: List<ProjectionReview>, options: DeckOptions): SwitchSchedule? {
            var schedule: LocalCardSchedule? = null
            events.sortedBy(ProjectionReview::reviewId).forEach { event ->
                if (event.reviewId > 0L) {
                    schedule = scheduler.review(card, schedule, event.rating, event.reviewedAtMillis, null, options)
                }
            }
            return schedule?.switchSchedule(nowMillis, studyDayPolicy)
        }
        val moves = eventsByCard.mapNotNull { (cardId, events) ->
            val card = collection.cards[cardId]?.copy(scheduling = JsonObject(emptyMap())) ?: return@mapNotNull null
            if (card.studyState == CardStudyState.Suspended) return@mapNotNull null
            val deckOptions = localContent.deckOptions[card.deckName]
            val before = scheduleUnder(card, events, deckOptions?.withSwitchOf(current) ?: current)
                ?: return@mapNotNull null
            val after = scheduleUnder(card, events, deckOptions?.withSwitchOf(next) ?: next) ?: return@mapNotNull null
            before to after
        }
        val recentReviews = eventsByCard.values.sumOf { events ->
            events.count { it.reviewedAtMillis in (nowMillis - 30 * MillisPerDay)..nowMillis }
        }
        return summarizeSchedulerSwitch(moves, nowMillis, recentReviews)
    }

    private fun upsert(schedule: LocalCardSchedule) = upsertLocalSchedule(queries, schedule)
}

/**
 * Deck options replay with the account's FSRS-7 switch time, spread of due dates and spaced retries: all are the
 * account's, not a deck's.
 */
private fun DeckOptions.withSwitchOf(account: DeckOptions): DeckOptions =
    copy(
        fsrs7SwitchedAtMillis = account.fsrs7SwitchedAtMillis,
        fuzzSinceMillis = account.fuzzSinceMillis,
        spacedRetriesSinceMillis = account.spacedRetriesSinceMillis,
    )

private data class ProjectionReview(
    val reviewId: Long,
    val reviewedAtMillis: Long,
    val rating: Rating,
)

private data class LocalProjectionReview(
    val cardId: Long,
    val noteGuid: String,
    val cardOrd: Int,
    val reviewId: Long,
    val reviewedAtMillis: Long,
    val rating: Rating?,
)

private fun SyncedCollection.portableIdentity(review: SyncReview): String? =
    review.noteGuid.takeIf(String::isNotBlank)?.let { portableIdentity(it, review.cardOrd) }
        ?: cards[review.sourceCardId]?.portableIdentity()

private fun SyncCard.portableIdentity(): String = portableIdentity(noteGuid, ord)
private fun portableIdentity(noteGuid: String, ord: Int): String = "$noteGuid\u0000$ord"
