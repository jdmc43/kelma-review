package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SystemBackNavigationTest {
    @Test
    fun backClosesSignInFirst() {
        assertEquals(
            SystemBackStep.CloseSignIn,
            systemBackStep(showSignIn = true, destination = CollectionDestination.Add, deckOpen = true),
        )
    }

    @Test
    fun backReturnsFromEveryOtherDestinationToDecks() {
        CollectionDestination.entries.filter { it != CollectionDestination.Decks }.forEach { destination ->
            assertEquals(
                SystemBackStep.OpenDecks,
                systemBackStep(showSignIn = false, destination = destination, deckOpen = false),
                destination.name,
            )
        }
    }

    @Test
    fun backLeavesAnOpenDeckForTheDeckList() {
        assertEquals(
            SystemBackStep.LeaveDeck,
            systemBackStep(showSignIn = false, destination = CollectionDestination.Decks, deckOpen = true),
        )
    }

    @Test
    fun onTheDeckListBackIsLeftToTheSystem() {
        assertNull(systemBackStep(showSignIn = false, destination = CollectionDestination.Decks, deckOpen = false))
    }
}
