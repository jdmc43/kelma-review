package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The review days match KelmaSync's: each case is one of its review-days tests
 * (internal/handler/review_days_test.go, review_days_changes_test.go), with the same history and the same numbers.
 */
class ReviewDaysTest {
    private val today = 1_000L
    private val dayMillis = 86_400_000L
    private val dayOf = { millis: Long -> millis.floorDiv(dayMillis) }

    /** k days before today, at an hour. */
    private fun at(k: Int, hour: Int = 10) = (today - k) * dayMillis + hour * 3_600_000L

    private fun answer(k: Int, interval: Int, ease: Int = 3, kind: Int = 1, card: Int = 0, receivedAfter: Long = 0) =
        ReviewDayEvent(at(k) + card, today - k, at(k) + card + receivedAfter, interval, ease, kind)

    /** A card and its events, given in its deck (where a card deleted since counts). */
    private fun card(id: Int, deck: String, vararg events: ReviewDayEvent, createdK: Int? = null) =
        ReviewDayCard(CardKey("guid-$id", 0), deck, events.map { it.copy(deck = deck) }, createdK?.let { today - it })

    private fun totals(days: ReviewDays, k: Int): List<Long> {
        val at = (today - k - days.from).toInt()
        return listOf(
            days.decks.values.sumOf { it.due[at] },
            days.decks.values.sumOf { it.arrived[at] },
            days.decks.values.sumOf { it.done[at] },
            days.decks.values.sumOf { it.answers[at] },
        )
    }

    @Test
    fun dueArrivedAndDoneFollowEachAnswersInterval() {
        val cards = listOf(
            card(1, "Deck", answer(10, 3), answer(7, 5)),
            card(2, "Deck", answer(10, 2), answer(6, 10)),
            card(3, "Deck", answer(5, -600, ease = 1, kind = 0), answer(4, 1, kind = 0), answer(3, 4)),
            card(4, "Deck", answer(10, 1)).copy(suspended = true, goneDay = today),
            card(5, "Deck", answer(9, 3), answer(8, 0, ease = 0, kind = 4)),
            card(6, "Deck", answer(1, 1)).copy(deleted = true, createdDay = today - 1),
            card(7, "Deck", answer(3, 30)),
        )
        val days = reviewDays(cards, today, dayOf)
        val want = mapOf(
            10 to listOf(0L, 0, 0, 3), 9 to listOf(0L, 0, 0, 1), 8 to listOf(1L, 1, 0, 0), 7 to listOf(2L, 1, 1, 1),
            6 to listOf(1L, 0, 1, 1), 5 to listOf(0L, 0, 0, 1), 4 to listOf(1L, 1, 1, 1), 3 to listOf(1L, 1, 1, 2),
            2 to listOf(1L, 1, 0, 0), 1 to listOf(1L, 0, 0, 1), 0 to listOf(2L, 0, 1, 0),
        )
        want.forEach { (k, row) -> assertEquals(row, totals(days, k), "$k days ago: due, arrived, done, answers") }
    }

    @Test
    fun aGroupIsServedNewCardsFirstWithinItsLimitsThenDueCardsOnlyWhileReviewed() {
        val cards = listOf(
            card(1, "German::A", answer(3, 1, kind = 0), createdK = 10),
            card(2, "German::A", answer(3, 1, kind = 0), createdK = 10),
            card(3, "German", answer(3, 2, kind = 0), createdK = 10),
            card(4, "German::A", createdK = 5),
            card(5, "German::A", answer(0, 1, kind = 0), createdK = 5),
            card(6, "French", answer(20, 1, kind = 0)),
        )
        val limits = { deck: String, _: Long -> if (deck == "German") DailyLimits(1, 2) else DailyLimits(20, 200) }
        val days = reviewDays(cards, today, dayOf)
        assertEquals(
            listOf(
                ReviewDayRow(today - 3, newServed = 1, newDone = 3, reviews = 3),
                ReviewDayRow(today - 2, due = 2, served = 1, newServed = 1),
                ReviewDayRow(today - 1, due = 3, served = 1, newServed = 1),
                ReviewDayRow(today, due = 3, served = 1, newServed = 1, newDone = 1, reviews = 1),
            ),
            days.rows(listOf("German", "German::A"), limits),
        )
        val french = days.rows(listOf("French"), limits)
        assertEquals(ReviewDayRow(today - 20, newServed = 1, newDone = 1, reviews = 1), french.first())
        assertEquals(ReviewDayRow(today - 7, due = 1, served = 1), french.last())
        assertEquals(14, french.size, "the deck counts while it is reviewed: 14 days after the answer")
    }

    @Test
    fun aCardAnsweredEarlyWasDueAndDoneAndOneSuspendedIsHandledTheDayItWent() {
        val cards = listOf(
            card(1, "D", answer(12, 6), answer(6, 6), answer(1, 10), createdK = 20),
            card(2, "D", answer(12, 6), answer(6, 6), createdK = 20),
            card(3, "D", answer(8, 5), createdK = 20).copy(suspended = true, goneDay = today - 1),
            card(4, "D", createdK = 10).copy(suspended = true, goneDay = today - 2),
            card(5, "D", answer(9, 8), answer(1, 10), createdK = 20).copy(suspended = true, goneDay = today - 1),
        )
        val rows = reviewDays(cards, today, dayOf).rows(listOf("D")) { _, _ -> DailyLimits(5, 6) }
            .associateBy(ReviewDayRow::day)
        val yesterday = rows.getValue(today - 1)
        assertEquals(listOf(3L, 3, 3, 0), listOf(yesterday.due, yesterday.done, yesterday.served, yesterday.newServed))
        val twoDaysAgo = rows.getValue(today - 2)
        assertEquals(listOf(0L, 1, 1), listOf(twoDaysAgo.due, twoDaysAgo.newServed, twoDaysAgo.newDone))
        assertEquals(0, rows[today - 3]?.due ?: 0)
        assertEquals(listOf(1L, 0), rows.getValue(today).let { listOf(it.due, it.done) })
        assertEquals(0, rows.getValue(today).newServed)
    }

    @Test
    fun aDayKeepsTheLimitsItHad() {
        val cards = (1..4).map { id ->
            val yesterday = if (id <= 2) listOf(answer(1, 11, card = id)) else emptyList()
            val events = listOf(answer(12, 11, card = id)) + yesterday
            ReviewDayCard(CardKey("limit-$id", 0), "L", events)
        }
        val limits = { _: String, day: Long -> if (day < today) DailyLimits(0, 2) else DailyLimits(0, 4) }
        val rows = reviewDays(cards, today, dayOf).rows(listOf("L"), limits).associateBy(ReviewDayRow::day)
        assertEquals(listOf(4L, 2, 2), rows.getValue(today - 1).let { listOf(it.due, it.served, it.done) })
        assertEquals(listOf(2L, 2, 0), rows.getValue(today).let { listOf(it.due, it.served, it.done) })
    }

    @Test
    fun everyDeckInATreeHoldsItsLimitsForEverythingUnderIt() {
        // Spanish › Verbs › Irregular: Verbs serves 2 new cards a day, its own and Irregular's together.
        val decks = mapOf("Spanish" to 1, "Spanish::Verbs" to 3, "Spanish::Verbs::Irregular" to 5)
        var id = 0
        val cards = decks.flatMap { (deck, count) ->
            (1..count).map { n ->
                val startedToday = if (n == 1) arrayOf(answer(0, 1, kind = 0)) else emptyArray()
                card(++id, deck, *startedToday, createdK = 2)
            }
        }
        val limits = { deck: String, _: Long ->
            if (deck == "Spanish::Verbs") DailyLimits(2, 200) else DailyLimits(20, 200)
        }
        val today = reviewDays(cards, this.today, dayOf).rows(listOf("Spanish"), limits).last()
        assertEquals(listOf(3L, 3), listOf(today.newServed, today.newDone), "1 from Spanish, 2 from under Verbs")
        assertEquals(StreakDay.Met, today.streakDay(this.today, this.today))
        val verbs = reviewDays(cards, this.today, dayOf).rows(listOf("Spanish::Verbs"), limits).last()
        assertEquals(listOf(2L, 2), listOf(verbs.newServed, verbs.newDone))
    }

    @Test
    fun aCardsLatestStateIsHowKelmaReviewHasItNow() {
        val cards = listOf(
            card(1, "P", answer(6, 6)).copy(current = ReviewDayCurrent.Due(today + 3)),
            card(2, "P", answer(6, 6)),
            card(3, "P", answer(10, 0, kind = 0)).copy(current = ReviewDayCurrent.Due(today + 20)),
            card(4, "P", answer(3, 30)).copy(current = ReviewDayCurrent.Due(today), dueSetAt = at(1, 12)),
            card(5, "P", answer(8, 2)).copy(current = ReviewDayCurrent.New),
            card(6, "P", answer(1, 30)),
        )
        val rows = reviewDays(cards, today, dayOf).rows(listOf("P")) { _, _ -> DailyLimits(0, 50) }
            .associateBy(ReviewDayRow::day)
        assertEquals(listOf(2L, 2), rows.getValue(today).let { listOf(it.due, it.served) }, "cards 2 and 4")
        assertEquals(0, rows[today - 5]?.due ?: 0)
    }

    @Test
    fun answersStillCountAfterTheirCardIsSuspendedOrDeleted() {
        val cards = listOf(
            card(1, "G", answer(2, 5, kind = 0), createdK = 20).copy(suspended = true, goneDay = today - 1),
            card(2, "G", answer(2, 5, kind = 0), createdK = 20),
            card(3, "G", answer(10, 7), answer(3, 9))
                .copy(deleted = true, createdDay = today - 10, goneDay = today - 1),
            card(4, "G", answer(9, 5), answer(4, 9)).copy(deleted = true, createdDay = today - 9),
        ) + (5..7).map { card(it, "G", createdK = 20) }
        val rows = reviewDays(cards, today, dayOf).rows(listOf("G")) { _, _ -> DailyLimits(2, 10) }
            .associateBy(ReviewDayRow::day)
        assertEquals(listOf(2L, 2), rows.getValue(today - 2).let { listOf(it.newServed, it.newDone) })
        assertEquals(listOf(1L, 1, 1), rows.getValue(today - 3).let { listOf(it.due, it.done, it.served) })
        assertEquals(listOf(1L, 1), rows.getValue(today - 4).let { listOf(it.due, it.done) })
        assertEquals(0, rows[today - 1]?.due ?: 0)
        assertEquals(0, rows[today]?.due ?: 0)
    }

    @Test
    fun aScheduleKelmaChangesNeverMakesAPastDayShort() {
        val minute = 60_000L
        val cards = listOf(
            card(1, "Deck", answer(10, 3, receivedAfter = minute), answer(5, 10, receivedAfter = minute)),
            card(2, "Deck", answer(10, 3, receivedAfter = minute)),
            card(3, "Deck", answer(4, 2, receivedAfter = minute)),
        )
        val days = reviewDays(cards, today, dayOf, activations = listOf(at(8, 12)))
        listOf(7, 6, 4, 3).forEach { k -> totals(days, k).let { assertEquals(it[0], it[2], "$k days ago") } }
        listOf(2, 1).forEach { k -> assertEquals(1, totals(days, k)[0], "$k days ago: only card 3") }
        assertEquals(listOf(1L, 1), totals(days, 5).let { listOf(it[0], it[2]) })
        assertEquals(listOf(1L, 0), totals(days, 2).let { listOf(it[1], it[2]) }, "card 3 as before")
        assertEquals(listOf(2L, 0), totals(days, 0).let { listOf(it[0], it[2]) })
        assertEquals(setOf(today - 8, today - 7), days.scheduleChanged)

        val older = reviewDays(cards, today, dayOf, activations = listOf(at(20, 12)))
        assertEquals(emptySet(), older.scheduleChanged, "a change before every answer changes nothing")
        assertEquals(true, totals(older, 7).let { it[0] > it[2] }, "without it, 7 days ago is short")
    }

    @Test
    fun aCardWaitingForItsPrerequisitesIsNotServedUnlessAnswered() {
        val waiting = setOf(today - 2, today - 1)
        val cards = listOf(card(1, "W", createdK = 3), card(2, "W", answer(1, 5, kind = 0), createdK = 3))
        val days = reviewDays(cards, today, dayOf) { _, day -> day in waiting }
        val rows = days.decks.getValue("W")
        val at = { k: Int -> (today - k - days.from).toInt() }
        assertEquals(listOf(2L, 0, 1, 1), listOf(3, 2, 1, 0).map { rows.newAvailable[at(it)] })
        assertNull(days.rows(listOf("W")) { _, _ -> DailyLimits(20, 200) }.firstOrNull { it.day == today - 2 })
    }
}
