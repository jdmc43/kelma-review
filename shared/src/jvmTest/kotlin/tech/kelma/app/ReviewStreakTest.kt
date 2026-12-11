package tech.kelma.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals

class ReviewStreakTest {
    /**
     * The website's streak engine (anki_ai_fastify: runStreak, services/progress-streak.js) wrote these cases
     * (scripts/review-streak-vectors.mjs); the file is the same in both repositories.
     */
    @Test
    fun theStreakIsTheWebsitesBlueFlameForEveryCase() {
        val text = checkNotNull(javaClass.getResource("/streak/review-streak-vectors.v1.json")).readText()
        val sha = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals("0e149929718f16b21ef504dbcf3b5839879a0eb7556dcfb36172b8ce10fbf4a3", sha)
        val cases = Json.parseToJsonElement(text).jsonObject.getValue("cases").jsonArray
        assertEquals(497, cases.size)
        cases.forEach { element ->
            val case = element.jsonObject
            val days = case.getValue("days").jsonPrimitive.content
            val first = case.getValue("first").jsonPrimitive.int
            val today = days.length - 1L
            val streak = runReviewStreak(today, first.takeIf { it >= 0 }?.toLong()) { day -> days[day.toInt()].state }
            val expected = ReviewStreak(
                current = case.getValue("current").jsonPrimitive.int,
                best = case.getValue("best").jsonPrimitive.int,
                freezes = case.getValue("freezes").jsonPrimitive.int,
                nextFreezeIn = case.getValue("next_freeze_in").jsonPrimitive.intOrNull,
                today = case.getValue("today_state").jsonPrimitive.content.state,
                todayDone = case.getValue("today_met").jsonPrimitive.boolean,
            )
            assertEquals(expected, streak, "days $days from $first")
        }
    }

    @Test
    fun aDayCountsWhenItsNewAndDueCardsAreAllDone() {
        val today = 10L
        fun row(served: Long, newServed: Long, done: Long, newDone: Long, changed: Boolean = false) =
            ReviewDayRow(5, served = served, newServed = newServed, done = done, newDone = newDone,
                scheduleChanged = changed)
        assertEquals(StreakDay.Rest, null.streakDay(5, today), "nothing to review")
        assertEquals(StreakDay.Met, row(3, 2, 3, 2).streakDay(5, today))
        assertEquals(StreakDay.Met, row(3, 0, 5, 1).streakDay(5, today), "more than served still counts")
        assertEquals(StreakDay.Short, row(3, 2, 3, 1).streakDay(5, today), "new cards count too")
        assertEquals(StreakDay.Missed, row(3, 2, 0, 0).streakDay(5, today))
        assertEquals(StreakDay.Rest, row(3, 2, 1, 0, changed = true).streakDay(5, today), "Kelma's change")
        assertEquals(StreakDay.Missed, row(3, 2, 0, 0, changed = true).streakDay(5, today), "but not a day not begun")
        assertEquals(StreakDay.Short, row(3, 2, 1, 0, changed = true).streakDay(today, today), "nor today")
    }

    private val Char.state: StreakDay
        get() = when (this) {
            'M' -> StreakDay.Met
            'R' -> StreakDay.Rest
            'S' -> StreakDay.Short
            else -> StreakDay.Missed
        }

    private val String.state: StreakDay
        get() = when (this) {
            "met" -> StreakDay.Met
            "rest" -> StreakDay.Rest
            "short" -> StreakDay.Short
            else -> StreakDay.Missed
        }
}
