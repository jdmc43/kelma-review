package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StoreRatingTest {
    private fun StoreRatingState.after(vararg days: Long): Pair<StoreRatingState, List<Long>> {
        var state = this
        val asked = days.filter { day -> state.completedOn(day).let { (next, ask) -> state = next; ask } }
        return state to asked
    }

    @Test
    fun asksOnTheFifthDayADeckIsCompleted() {
        val (state, asked) = StoreRatingState().after(100, 100, 100, 101, 103, 107, 110, 111)
        assertEquals(listOf(110L), asked)
        assertEquals(110L, state.askedOn)
    }

    @Test
    fun thenWaitsFourMonths() {
        val asked = StoreRatingState(askedOn = 110)
        assertTrue(asked.after(111, 112, 113, 114, 115, 116, 229).second.isEmpty())
        assertEquals(listOf(230L), asked.after(111, 112, 113, 114, 115, 116, 230, 231).second)
    }

    @Test
    fun aRegistryWrittenBeforeThisStillOpens() {
        val storage = object : LocalAccountRegistryStorage {
            var kept: String? = """{"initialized":true}"""
            override fun read() = kept
            override fun write(value: String) { kept = value }
        }
        val registry = LocalAccountRegistry(storage)
        (1L..4L).forEach { assertFalse(registry.completedDeckOn(it)) }
        assertTrue(LocalAccountRegistry(storage).completedDeckOn(5))
    }
}
