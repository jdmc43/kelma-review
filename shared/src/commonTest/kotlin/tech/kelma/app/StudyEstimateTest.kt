package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StudyEstimateTest {
    @Test
    fun paceIsTheLearnersOwnAverageWithEachAnswerCountedUpToAMinute() {
        assertNull(StudyPace.of(listOf(8_000, 9_000, 10_000, 11_000)).millisPerAnswer, "too few answers to tell")
        assertEquals(10_000, (StudyPace.of(listOf(8_000, 9_000, 10_000, 11_000)) + 12_000).millisPerAnswer, "each answer adds")
        assertEquals(
            16_000,
            StudyPace.of(listOf(5_000, 5_000, 5_000, 5_000, 600_000, 0, -3)).millisPerAnswer,
            "a long pause counts a minute; answers without a time don't count",
        )
    }

    @Test
    fun cardsLeftCountTopLevelDecksOnceBecauseParentsIncludeTheirSubdecks() {
        val decks = listOf(
            deck("French", new = 10, learning = 2, due = 30),
            deck("French::Verbs", new = 4, learning = 0, due = 10),
            deck("Maths", new = 0, learning = 1, due = 3),
        )
        assertEquals(46, remainingStudyCards(decks))
    }

    @Test
    fun theNextStepSaysHowManyCardsAndAboutHowLong() {
        assertEquals("Study 46 cards · about 8 min", deckListSummary(46, 0, 0, paceMillis = 10_000))
        assertEquals("Study 1 card · about 1 min", deckListSummary(1, 0, 0, paceMillis = 4_000))
        assertEquals("Study 46 cards", deckListSummary(46, 0, 0, paceMillis = null), "no estimate without history")
        assertEquals(
            "Studied 20 cards in 4 minutes today (12.0s/card) · 26 left, about 5 min",
            deckListSummary(26, 20, 240_000, paceMillis = 11_000),
        )
        assertEquals("Studied 3 cards today", deckListSummary(0, 3, 0, paceMillis = null))
        assertEquals("All caught up for today", deckListSummary(0, 0, 0, paceMillis = 9_000))
    }

    private fun deck(name: String, new: Int, learning: Int, due: Int) =
        DeckSummary(id = name, name = name, cards = emptyList(), newCount = new, learningCount = learning, dueCount = due)
}
