package tech.kelma.app

import androidx.compose.runtime.Composable

/** What the system Back gesture does on a phone, from the innermost screen outwards. */
internal enum class SystemBackStep { CloseSignIn, OpenDecks, LeaveDeck }

/**
 * Back closes sign-in, returns from any other destination to Decks, and leaves a deck's reviewer or
 * overview for the deck list. On the deck list itself it is null: the system closes the app, as usual.
 */
internal fun systemBackStep(
    showSignIn: Boolean,
    destination: CollectionDestination,
    deckOpen: Boolean,
): SystemBackStep? = when {
    showSignIn -> SystemBackStep.CloseSignIn
    destination != CollectionDestination.Decks -> SystemBackStep.OpenDecks
    deckOpen -> SystemBackStep.LeaveDeck
    else -> null
}

/** Wires the system Back gesture (Android) to [systemBackStep]; desktop and iOS have no such gesture. */
@Composable
internal fun SystemBackNavigation(
    showSignIn: Boolean,
    destination: CollectionDestination,
    deckOpen: Boolean,
    onCloseSignIn: () -> Unit,
    onOpenDecks: () -> Unit,
    onLeaveDeck: () -> Unit,
) {
    val step = systemBackStep(showSignIn, destination, deckOpen)
    SystemBackHandler(enabled = step != null) {
        when (step) {
            SystemBackStep.CloseSignIn -> onCloseSignIn()
            SystemBackStep.OpenDecks -> onOpenDecks()
            SystemBackStep.LeaveDeck -> onLeaveDeck()
            null -> Unit
        }
    }
}
