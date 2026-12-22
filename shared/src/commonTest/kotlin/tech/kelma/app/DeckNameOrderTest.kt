package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class DeckNameOrderTest {
    @Test
    fun aDecksSubdecksFollowItBeforeAnotherDeckWhoseNameStartsTheSame() {
        val names = listOf("German path test", "German::Vocabulary", "german", "German path test::Grammar", "German::Grammar", "French")

        assertEquals(
            listOf("French", "german", "German::Grammar", "German::Vocabulary", "German path test", "German path test::Grammar"),
            names.sortedWith(DeckNameOrder),
        )
    }
}
