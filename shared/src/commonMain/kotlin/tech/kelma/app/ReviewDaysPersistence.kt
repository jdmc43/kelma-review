package tech.kelma.app

import kotlinx.serialization.json.Json
import tech.kelma.db.KelmaDatabase

/** A due date set by hand is a day: its UTC midnight (as KelmaSync and the website read it). */
private const val MillisPerUtcDay = 86_400_000L

/** The review days of a collection and each deck's limits as they were each day: what the streaks are made of. */
internal class ReviewDayHistory(private val days: ReviewDays, private val limits: DeckLimitDays) {
    /** The review streak of [roots] (decks with their subdecks; every top-level deck for the whole collection). */
    fun streak(roots: Collection<String>): ReviewStreak = days.streak(roots, limits::on)

    /** The study days of [roots] as the streak counts them (ReviewDayGroups.kt). */
    fun rows(roots: Collection<String>): List<ReviewDayRow> = days.rows(roots, limits::on)

    val today: Long get() = days.today
}

/**
 * The review days of the displayed [collection] (ReviewDays.kt), from its whole history: KelmaSync's revlog and the
 * answers given here and not yet synced, with how Kelma Review has each card now ([reviews]: its schedule, a due date
 * set by hand, a reset). Today's limits of every deck are noted on the way (DeckLimitDays).
 */
internal fun readReviewDayHistory(
    database: KelmaDatabase,
    json: Json,
    collection: SyncedCollection,
    local: LocalContentSnapshot,
    reviews: LocalReviewSnapshot,
    policy: AccountStudyDayPolicy,
    nowMillis: Long,
): ReviewDayHistory {
    val dayOf = { millis: Long -> studyDayAt(millis, policy) }
    val today = dayOf(nowMillis)
    val all = reviewDayCards(database, json, collection, local, reviews, policy, nowMillis)
    val from = today - ReviewDaysWindow
    val deckOn = { deck: String -> collection.effectiveDeckOptions(deck, local.deckOptions).usePrerequisites }
    val gates = ReviewDayGates.of(all, local.cardLinks, from, today, deckOn)
    val days = reviewDays(all, today, dayOf, schedulerChanges(database, json), gates::waits)
    val limits = DeckLimitDays.noted(database, today) { deck ->
        val options = collection.effectiveDeckOptions(deck, local.deckOptions)
        DailyLimits(options.newCardsPerDay, options.maximumReviewsPerDay)
    }
    limits.note(collection.deckNames + days.decks.keys)
    return ReviewDayHistory(days, limits)
}

/** Every card of the collection's history with its events and how Kelma Review has it now, deleted ones too. */
internal fun reviewDayCards(
    database: KelmaDatabase,
    json: Json,
    collection: SyncedCollection,
    local: LocalContentSnapshot,
    reviews: LocalReviewSnapshot,
    policy: AccountStudyDayPolicy,
    nowMillis: Long,
): List<ReviewDayCard> {
    val queries = database.kelmaQueries
    val dayOf = { millis: Long -> studyDayAt(millis, policy) }
    val events = loadReviewDayEvents(database, json, local.deckOverrides, dayOf)
    val dueDates = loadEffectiveDueDates(queries)
    val resets = queries.selectLocalCardResets { _, _, cardId, _, clientModifiedAt, _ -> cardId to clientModifiedAt }
        .executeAsList().toMap()
    val suspendedAt = queries.selectLocalCardStudyStates { noteGuid, cardOrd, _, _, clientModifiedAt, _ ->
        CardKey(noteGuid, cardOrd.toInt()) to clientModifiedAt
    }.executeAsList().toMap()
    val cards = collection.cards.values.filter { it.noteGuid in collection.notes }.map { card ->
        val history = events[card.cardKey].orEmpty()
        val lastAnswerAt = history.lastOrNull { it.answer }?.at
        val dueDate = dueDates[card.cardId]?.takeIf { lastAnswerAt == null || lastAnswerAt < it.modifiedAtMillis }
        val schedule = reviews.schedules[card.cardId]
        val resetAt = maxOf(resets[card.cardId] ?: 0L, rfc3339ToEpochMillis(card.scheduleResetClientModifiedAt) ?: 0L)
        ReviewDayCard(
            key = card.cardKey,
            deck = card.deckName,
            events = history,
            createdDay = card.createdAtMillis(nowMillis)?.let(dayOf),
            suspended = card.studyState == CardStudyState.Suspended,
            goneDay = if (card.studyState == CardStudyState.Suspended) {
                (suspendedAt[card.cardKey] ?: card.suspendedAtMillis())?.let(dayOf)
            } else {
                null
            },
            current = when {
                dueDate != null -> ReviewDayCurrent.Due(dueDate.dueAtMillis / MillisPerUtcDay)
                schedule != null -> ReviewDayCurrent.Due(dayOf(schedule.dueAtMillis))
                lastAnswerAt != null -> ReviewDayCurrent.New
                else -> ReviewDayCurrent.History
            },
            dueSetAt = dueDate?.modifiedAtMillis ?: 0L,
            resetDay = resetAt.takeIf { it > 0 }?.let(dayOf),
        )
    }
    // Cards deleted since: their answers still happened.
    val existing = cards.mapTo(mutableSetOf(), ReviewDayCard::key)
    val deleted = events.filterKeys { it !in existing }.map { (key, history) ->
        ReviewDayCard(key, history.last().deck, history, createdDay = history.first().day, deleted = true)
    }
    return cards + deleted
}

/** Each card's events, oldest first: KelmaSync's revlog without undone answers, then this device's unsynced ones. */
private fun loadReviewDayEvents(
    database: KelmaDatabase,
    json: Json,
    deckOverrides: Map<String, String?>,
    dayOf: (Long) -> Long,
): Map<CardKey, List<ReviewDayEvent>> {
    val queries = database.kelmaQueries
    val deckOf = { deck: String -> deck.remapDownloadedDeckName(deckOverrides) ?: deck }
    val synced = queries.selectActiveReviews {
            reviewId, _, noteGuid, cardOrd, deckName, ease, interval, _, _, _, kind, _, modifiedAt ->
        CardKey(noteGuid, cardOrd.toInt()) to ReviewDayEvent(
            at = reviewId,
            day = dayOf(reviewId),
            received = rfc3339ToEpochMillis(modifiedAt) ?: reviewId,
            interval = interval.toInt(),
            ease = ease.toInt(),
            kind = kind.toInt(),
            deck = deckOf(deckName),
        )
    }.executeAsList()
    val syncedIds = synced.mapTo(mutableSetOf()) { it.second.at }
    val pending = queries.selectAllLocalReviewEvents {
            _, _, noteGuid, cardOrd, deckName, rating, reviewedAt, _, _, _, afterJson, wasNew, reviewId, _, _ ->
        val after = runCatching { json.decodeFromString<LocalCardSchedule>(afterJson) }.getOrNull()
        val day = dayOf(reviewedAt)
        // An answer's interval as it will reach KelmaSync: days, or seconds for a step due the same day.
        val interval = after?.let {
            val dueDay = dayOf(it.dueAtMillis)
            if (dueDay > day) {
                (dueDay - day).toInt()
            } else {
                -((it.dueAtMillis - reviewedAt) / 1_000L).coerceAtLeast(1).toInt()
            }
        } ?: 0
        CardKey(noteGuid, cardOrd.toInt()) to ReviewDayEvent(
            at = reviewId,
            day = day,
            received = reviewedAt,
            interval = interval,
            ease = Rating.valueOf(rating).ordinal + 1,
            kind = if (wasNew != 0L) 0 else 1,
            deck = deckOf(deckName),
        )
    }.executeAsList().filter { it.second.at !in syncedIds }
    return (synced + pending).groupBy({ it.first }, { it.second }).mapValues { (_, list) -> list.sortedBy { it.at } }
}

/**
 * When the scheduler's settings changed (re-dating the cards), oldest first. The first settings are a change too:
 * before them the cards had Kelma's default scheduler (a switch to FSRS-7 re-dates every card), as KelmaSync counts
 * every profile it activates.
 */
private fun schedulerChanges(database: KelmaDatabase, json: Json): List<Long> {
    val versions = database.kelmaQueries.selectLocalSchedulerProfileVersions { settings, createdAt ->
        runCatching { json.decodeFromString<SchedulerProfileSettings>(settings) }.getOrNull() to createdAt
    }.executeAsList()
    val changed = versions.zipWithNext().filter { (before, after) -> before.first != after.first }.map { it.second.second }
    return listOfNotNull(versions.firstOrNull()?.second) + changed
}

private fun SyncCard.suspendedAtMillis(): Long? =
    listOfNotNull(rfc3339ToEpochMillis(studyStateClientModifiedAt), rfc3339ToEpochMillis(studyStateModifiedAt))
        .minOrNull()

/**
 * Each deck's limits on each study day: the last noted on or before it, else the first noted, else today's.
 * [note] writes a deck's limits for today when they differ from the last noted (a change during a day counts for
 * it: its last setting).
 */
internal class DeckLimitDays private constructor(
    private val database: KelmaDatabase,
    private val today: Long,
    private val todays: (String) -> DailyLimits,
    private val noted: MutableMap<String, MutableList<Pair<Long, DailyLimits>>>,
) {
    fun on(deck: String, day: Long): DailyLimits {
        val days = noted[deck] ?: return todays(deck)
        return days.lastOrNull { it.first <= day }?.second ?: days.first().second
    }

    fun note(decks: Collection<String>) {
        val queries = database.reviewDaysQueries
        database.transaction {
            decks.forEach { deck ->
                val limits = todays(deck)
                val days = noted.getOrPut(deck) { mutableListOf() }
                if (days.lastOrNull()?.second == limits) return@forEach
                queries.upsertDeckLimitDay(deck, today, limits.newCards.toLong(), limits.reviews.toLong())
                days.removeAll { it.first == today }
                days += today to limits
            }
        }
    }

    companion object {
        fun noted(database: KelmaDatabase, today: Long, todays: (String) -> DailyLimits): DeckLimitDays {
            val rows = database.reviewDaysQueries.selectDeckLimitDays { deck, day, newLimit, reviewLimit ->
                deck to (day to DailyLimits(newLimit.toInt(), reviewLimit.toInt()))
            }.executeAsList()
            val noted = rows.groupBy({ it.first }, { it.second })
                .mapValuesTo(mutableMapOf()) { it.value.toMutableList() }
            return DeckLimitDays(database, today, todays, noted)
        }
    }
}
