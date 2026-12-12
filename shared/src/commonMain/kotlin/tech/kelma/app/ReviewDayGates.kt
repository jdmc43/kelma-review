package tech.kelma.app

/**
 * Which cards waited for their prerequisites at the start of each study day, for the review days (ReviewDays.kt):
 * the frontier every Kelma surface computes (ReviewFrontier.kt), evaluated each day with the answers before it,
 * suspension and each deck's switch (KelmaSync's summary_review_days_gates.go). KelmaSync keeps when each link was
 * made; Kelma Review knows only the links it has now, so every past day is judged with them.
 */
internal class ReviewDayGates private constructor(
    private val from: Long,
    private val waiting: Map<CardKey, BooleanArray>,
) {
    fun waits(card: CardKey, day: Long): Boolean {
        val days = waiting[card] ?: return false
        val slot = (day - from).toInt()
        return slot in days.indices && days[slot]
    }

    companion object {
        val None = ReviewDayGates(0, emptyMap())

        fun of(
            cards: List<ReviewDayCard>,
            links: Set<CardLink>,
            from: Long,
            today: Long,
            deckOn: (String) -> Boolean,
        ): ReviewDayGates {
            if (links.isEmpty()) return None
            val endpoints = links.flatMapTo(mutableSetOf()) { listOf(it.prerequisite, it.dependent) }
            val linked = cards.filter { it.key in endpoints && !it.deleted }.map(::LinkedCard)
            val size = (today - from + 1).toInt()
            val waiting = mutableMapOf<CardKey, BooleanArray>()
            var previous: Map<CardKey, FrontierCard>? = null
            var frontier = ReviewFrontier.Empty
            for (day in from..today) {
                val states = linked.filter { (it.card.createdDay ?: from) <= day }
                    .associate { it.card.key to it.stateAt(day, deckOn) }
                if (states != previous) {
                    frontier = ReviewFrontier.compute(links, states)
                    previous = states
                }
                frontier.waiting.keys.forEach { key ->
                    waiting.getOrPut(key) { BooleanArray(size) }[(day - from).toInt()] = true
                }
            }
            return ReviewDayGates(from, waiting)
        }
    }
}

/** A linked card's latest answer as of each day: answers (Again or a pass) and resets to new, in time order. */
private class LinkedCard(val card: ReviewDayCard) {
    private val changes: List<Pair<Long, FrontierAnswer>> = buildList {
        card.events.forEach { event ->
            when {
                event.answer -> add(event.day to if (event.ease == 1) FrontierAnswer.Again else FrontierAnswer.Pass)
                event.resetToNew -> add(event.day to FrontierAnswer.None)
            }
        }
    }
    private var position = 0

    /** Days are asked in order, so the position only moves forward. */
    fun stateAt(day: Long, deckOn: (String) -> Boolean): FrontierCard {
        while (position < changes.size && changes[position].first < day) position++
        val answer = when {
            card.current == ReviewDayCurrent.New && card.resetDay?.let { it < day } == true -> FrontierAnswer.None
            position > 0 -> changes[position - 1].second
            else -> FrontierAnswer.None
        }
        return FrontierCard(
            answer = answer,
            suspended = card.suspended && (card.goneDay == null || card.goneDay < day),
            deckOn = deckOn(card.deck),
        )
    }
}
