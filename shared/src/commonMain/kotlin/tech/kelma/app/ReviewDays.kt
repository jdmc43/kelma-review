package tech.kelma.app

/**
 * Reviews per study day, deck by deck, rebuilt from the review history: the days behind the review streak
 * (ReviewStreak.kt). The rules are KelmaSync's review-days summary (internal/handler/summary_review_days.go, which
 * the website's blue flame reads), so a deck's streak here is the flame's:
 *
 * - due: cards due that day (overdue ones included); arrived: those that came due that day; done: those answered.
 * - newAvailable: new cards that day (from when they were made until their first answer); newDone: those started.
 * - A card's due day after its last answer of a day is that day plus the answer's interval (negative intervals are
 *   seconds: learning steps); its latest state is how Kelma Review has it now ([ReviewDayCurrent]). Answered before
 *   that day (Kelma works due dates out again from the whole history), it was due and done the day it was answered.
 * - A card suspended or deleted since still counts the days it was answered, and counts as handled the day it went
 *   when it was due or new then; nothing after.
 * - A schedule Kelma changes never makes a past day short: a card re-dated after an answer (a scheduler change, a
 *   due date set by hand) counts only the day it was next answered, served and done there; unanswered since, from
 *   today. The day a scheduler change took effect, and the day after, are marked ([ReviewDays.scheduleChanged]).
 * - A card that waited for its prerequisites at the start of a day wasn't served (ReviewDayGates.kt), unless it was
 *   answered that day.
 */
internal const val ReviewDaysWindow = 400

/** One event of a card's history: KelmaSync's revlog row, or an answer given here and not yet synced. */
internal data class ReviewDayEvent(
    /** When it happened (its review id), Unix ms. */
    val at: Long,
    val day: Long,
    /** When KelmaSync received it (an answer not yet synced: when it was given). */
    val received: Long,
    /** Days; negative: seconds (learning steps); 0 with kind 4: reset to new. */
    val interval: Int,
    val ease: Int,
    val kind: Int,
    /** The deck it was given in (a card deleted since counts there). */
    val deck: String = "",
) {
    val answer: Boolean get() = ease in 1..4 && kind <= 3
    val resetToNew: Boolean get() = !answer && kind == 4 && interval == 0
}

/** How Kelma Review has a card now: its due day, new again (reset), or as its last answer left it. */
internal sealed interface ReviewDayCurrent {
    data object History : ReviewDayCurrent

    data object New : ReviewDayCurrent

    data class Due(val day: Long) : ReviewDayCurrent
}

internal data class ReviewDayCard(
    val key: CardKey,
    val deck: String,
    /** Oldest first. */
    val events: List<ReviewDayEvent>,
    /** The study day it was made; null when not known (from the window's start). */
    val createdDay: Long? = null,
    /** Gone (suspended or deleted), and the study day it went when known. */
    val suspended: Boolean = false,
    val deleted: Boolean = false,
    val goneDay: Long? = null,
    val current: ReviewDayCurrent = ReviewDayCurrent.History,
    /** When its due date was last set by hand (Unix ms), 0 for never. */
    val dueSetAt: Long = 0,
    /** The study day its schedule was last reset to new, when it was. */
    val resetDay: Long? = null,
)

/** One deck's days: index 0 is [ReviewDays.from]. */
internal class DeckReviewDays(size: Int) {
    val due = LongArray(size)
    val arrived = LongArray(size)
    val done = LongArray(size)
    val newAvailable = LongArray(size)
    val newDone = LongArray(size)
    val answers = LongArray(size)
    /**
     * Due and new cards answered that day still in a learning step due that same day (as the day ended; today: now):
     * the reviewer still has them, so the day under way isn't done (KelmaSync's steps, new_steps).
     */
    val steps = LongArray(size)
    val newSteps = LongArray(size)
}

internal class ReviewDays(
    val from: Long,
    val today: Long,
    val decks: Map<String, DeckReviewDays>,
    val scheduleChanged: Set<Long>,
)

/**
 * The review days of [cards] from [today] − [ReviewDaysWindow] to [today]. [dayOf] maps Unix ms to a study day;
 * [activations] are when the scheduler changed (Unix ms); [waits] says whether a card waited for its prerequisites
 * at the start of a day.
 */
internal fun reviewDays(
    cards: List<ReviewDayCard>,
    today: Long,
    dayOf: (Long) -> Long,
    activations: List<Long> = emptyList(),
    waits: (CardKey, Long) -> Boolean = { _, _ -> false },
): ReviewDays {
    val from = today - ReviewDaysWindow
    val builder = ReviewDaysBuilder(from, today, dayOf, activations, waits)
    cards.forEach(builder::add)
    val firstReceived = cards.flatMap { card -> card.events.filter { it.answer }.map { it.received } }.minOrNull()
    val changed = buildSet {
        if (firstReceived != null) {
            activations.filter { it > firstReceived }.map(dayOf).forEach { day ->
                add(day)
                add(day + 1)
            }
        }
    }
    return ReviewDays(from, today, builder.decks, changed)
}

private class ReviewDaysBuilder(
    val from: Long,
    val today: Long,
    val dayOf: (Long) -> Long,
    val activations: List<Long>,
    val waits: (CardKey, Long) -> Boolean,
) {
    val decks = mutableMapOf<String, DeckReviewDays>()
    private val size = (today - from + 1).toInt()

    private fun deck(name: String) = decks.getOrPut(name) { DeckReviewDays(size) }

    private fun inWindow(day: Long) = day in from..today

    private fun slot(day: Long) = (day - from).toInt()

    /** A new card's days, without those it waited (unless it was started that day: [answeredDay]). */
    private fun DeckReviewDays.newRange(key: CardKey, start: Long, end: Long, answeredDay: Long?) {
        for (day in maxOf(start, from)..minOf(end, today)) {
            if (day != answeredDay && waits(key, day)) continue
            newAvailable[slot(day)]++
        }
    }

    private fun DeckReviewDays.handled(day: Long, isNew: Boolean) {
        if (isNew) {
            newAvailable[slot(day)]++
            newDone[slot(day)]++
        } else {
            due[slot(day)]++
            done[slot(day)]++
        }
    }

    fun add(card: ReviewDayCard) {
        val created = card.createdDay ?: from
        if (card.events.none { it.answer }) {
            addUnanswered(card, created)
            return
        }
        val deckName = if (card.deleted) card.events.last().deck.ifEmpty { card.deck } else card.deck
        val days = deck(deckName)
        card.events.filter { it.answer && inWindow(it.day) }.forEach { days.answers[slot(it.day)]++ }
        val gone = card.suspended || card.deleted
        val cut = when {
            !gone -> today
            card.goneDay != null -> card.goneDay - 1
            card.deleted -> card.events.last().day
            else -> Long.MIN_VALUE
        }
        // New: from when it was made (or reset) until its first answer.
        var isNew = true
        var newStart = created
        var startedDay: Long? = null
        card.events.forEach { event ->
            if (event.answer && isNew) {
                startedDay = event.day
                when {
                    event.day > cut -> Unit
                    gone -> if (inWindow(event.day)) days.handled(event.day, isNew = true)
                    else -> {
                        if (event.day >= newStart) days.newRange(card.key, newStart, event.day, event.day)
                        if (inWindow(event.day)) days.newDone[slot(event.day)]++
                    }
                }
                isNew = false
            } else if (event.resetToNew) {
                isNew = true
                newStart = event.day + 1
            }
        }
        val states = dayStates(card)
        // Left in a learning step due the same day: the reviewer still has it that day (a failed card, a new one
        // started that day).
        if (!gone) {
            states.filter { it.answer && it.pending && it.dueDay == it.day && inWindow(it.day) }.forEach { state ->
                if (state.day == startedDay) days.newSteps[slot(state.day)]++ else days.steps[slot(state.day)]++
            }
        }
        if (isNew && !gone) days.newRange(card.key, newStart, today, null)
        states.forEachIndexed { index, state -> addDue(card, days, states, index, cut, gone) }
        if (gone) addGoneDay(card, days, states, isNew, newStart, startedDay)
    }

    private fun addUnanswered(card: ReviewDayCard, created: Long) {
        val days = deck(card.deck)
        when {
            !card.suspended && !card.deleted -> days.newRange(card.key, created, today, null)
            // A new card suspended since: handled the day it was suspended.
            card.goneDay != null && inWindow(card.goneDay) && card.goneDay >= created ->
                days.handled(card.goneDay, isNew = true)
        }
    }

    /** The last state of each day the card had events, with how Kelma Review has it now for the latest. */
    private fun dayStates(card: ReviewDayCard): List<DayState> {
        val states = mutableListOf<DayState>()
        card.events.forEach { event ->
            val dueDay = when {
                event.interval > 0 -> event.day + event.interval
                event.interval < 0 -> dayOf(event.at + -event.interval * 1_000L)
                else -> event.day
            }
            val state = DayState(event.day, dueDay, pending = !event.resetToNew, answer = event.answer,
                firstAt = event.at, received = event.received)
            val last = states.lastOrNull()
            if (last != null && last.day == event.day) {
                states[states.lastIndex] = state.copy(answer = state.answer || last.answer, firstAt = last.firstAt)
            } else {
                states += state
            }
        }
        val last = states.lastOrNull()
        if (last != null && last.pending) {
            states[states.lastIndex] = when (val current = card.current) {
                ReviewDayCurrent.History -> last
                ReviewDayCurrent.New -> last.copy(pending = false)
                is ReviewDayCurrent.Due -> last.copy(dueDay = current.day)
            }
        }
        return states
    }

    private fun addDue(card: ReviewDayCard, days: DeckReviewDays, states: List<DayState>, index: Int, cut: Long,
        gone: Boolean) {
        val state = states[index]
        if (!state.pending) return
        val next = states.getOrNull(index + 1)
        val start = maxOf(state.dueDay, state.day + 1)
        val answered = next != null && next.day <= cut
        val end = if (answered) next.day else cut
        val answeredThen = answered && next.answer
        if (!gone && rescheduledBetween(card.dueSetAt, state.received, next?.firstAt)) {
            // Re-dated after this answer: it counts the day it was next answered; unanswered since, from today.
            when {
                answeredThen && inWindow(end) -> days.handled(end, isNew = false)
                !answered && start <= today && !waits(card.key, today) -> {
                    days.due[slot(today)]++
                    if (start == today) days.arrived[slot(today)]++
                }
            }
            return
        }
        if (start > end) {
            // Answered before its due day here: Kelma served it that day, so it was due and done.
            if (answeredThen && inWindow(end)) days.handled(end, isNew = false)
            return
        }
        if (gone) {
            if (answeredThen && end >= from) {
                if (start == end) days.arrived[slot(end)]++
                days.handled(end, isNew = false)
            }
            return
        }
        if (start >= from && !(waits(card.key, start) && !(answered && start == end))) days.arrived[slot(start)]++
        for (day in maxOf(start, from)..end) {
            if (answered && day == end) {
                days.handled(day, isNew = false)
            } else if (!waits(card.key, day)) {
                days.due[slot(day)]++
            }
        }
    }

    /** The day it went: handled, when it was due or new that day (it had used up its place in the day). */
    private fun addGoneDay(card: ReviewDayCard, days: DeckReviewDays, states: List<DayState>, isNew: Boolean,
        newStart: Long, startedDay: Long?) {
        val goneDay = card.goneDay ?: return
        if (!inWindow(goneDay)) return
        if ((isNew && goneDay >= newStart) || startedDay == goneDay) {
            days.handled(goneDay, isNew = true)
            return
        }
        states.forEachIndexed { index, state ->
            if (!state.pending || state.day >= goneDay) return@forEachIndexed
            val next = states.getOrNull(index + 1)
            if (next != null && next.day < goneDay) return@forEachIndexed
            val answeredThatDay = next != null && next.day == goneDay && next.answer
            if (maxOf(state.dueDay, state.day + 1) <= goneDay || answeredThatDay) days.handled(goneDay, isNew = false)
        }
    }

    /** A change after the answer reached KelmaSync and before the card's next answer re-dated it. */
    private fun rescheduledBetween(cardChange: Long, received: Long, next: Long?): Boolean {
        fun within(at: Long) = at > received && (next == null || at < next)
        return (cardChange > 0 && within(cardChange)) || activations.any(::within)
    }
}

private data class DayState(
    val day: Long,
    val dueDay: Long,
    val pending: Boolean,
    val answer: Boolean,
    val firstAt: Long,
    val received: Long,
)
