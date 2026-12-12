package tech.kelma.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class CreateDeckDialogUiTest {
    @Test
    fun deckGearOffersStyledFunctionalActionsForLocallyManagedDecks() = runComposeUiTest {
        val addedTo = AtomicReference<String?>(null)
        val browsed = AtomicReference<String?>(null)
        val optioned = AtomicReference<String?>(null)
        val exported = AtomicReference<String?>(null)
        val collectionExported = AtomicReference(false)
        val renamed = AtomicReference<Pair<String, String>?>(null)
        val deleted = AtomicReference<String?>(null)
        val deck = DeckSummary("Local", "Local", emptyList(), 0, 0, 0)
        val downloadedDeck = DeckSummary("Downloaded", "Downloaded", emptyList(), 0, 0, 0)
        setContent {
            KelmaTheme {
                DesktopDeckListScreen(
                    decks = listOf(deck, downloadedDeck),
                    signedIn = false,
                    syncing = false,
                    syncMessage = null,
                    syncMessageIsError = false,
                    summary = "",
                    localCardCount = 0,
                    canUndo = false,
                    onUndo = {},
                    onAdd = {},
                    onCreateDeck = { null },
                    deckManagement = DeckManagementActions(
                        onAddCards = { addedTo.set(it) },
                        onBrowseCards = { browsed.set(it) },
                        onOptions = { optioned.set(it) },
                        onExport = { exported.set(it) },
                        onRename = { old, new -> renamed.set(old to new); null },
                        onDelete = { name -> deleted.set(name); null },
                    ),
                    onExportCollection = { collectionExported.set(true) },
                    onOpenDeck = {},
                    onSignIn = {},
                    onSync = {},
                )
            }
        }

        onNodeWithContentDescription("Sync now").assertIsDisplayed()
        onNodeWithText("Ctrl/Cmd+S").assertIsDisplayed()
        onNodeWithText("Export").assertIsDisplayed().performClick()
        assertEquals(true, collectionExported.get())
        chooseDeck("Local")
        onNodeWithTag("deck-menu-rename").assertIsDisplayed().assertIsEnabled()
        onNodeWithTag("deck-menu-options").assertIsDisplayed().assertIsEnabled()
        onNodeWithTag("deck-menu-export").assertIsDisplayed().assertIsEnabled()
        onNodeWithText("Add cards").assertIsDisplayed()
        onNodeWithText("Browse cards").assertIsDisplayed()
        onNodeWithText("Delete").assertIsDisplayed()

        onNodeWithTag("deck-menu-options").performClick()
        assertEquals("Local", optioned.get())
        chooseDeck("Local")
        onNodeWithTag("deck-menu-export").performClick()
        assertEquals("Local", exported.get())
        chooseDeck("Local")
        onNodeWithText("Add cards").performClick()
        assertEquals("Local", addedTo.get())
        chooseDeck("Local")
        onNodeWithText("Browse cards").performClick()
        assertEquals("Local", browsed.get())
        chooseDeck("Local")
        onNodeWithText("Rename").performClick()
        onNodeWithTag("rename-deck-name").performTextReplacement("Study")
        onNodeWithText("Rename").performClick()
        waitUntil { renamed.get() != null }
        assertEquals("Local" to "Study", renamed.get())

        chooseDeck("Local")
        onNodeWithText("Delete").performClick()
        onNodeWithTag("delete-deck-confirm").performClick()
        waitUntil { deleted.get() != null }
        assertEquals("Local", deleted.get())

        chooseDeck("Downloaded")
        onNodeWithText("Add cards").assertIsDisplayed()
        onNodeWithText("Browse cards").assertIsDisplayed()
        onNodeWithTag("deck-menu-rename").assertIsDisplayed().assertIsEnabled()
        onNodeWithTag("deck-menu-options").assertIsDisplayed().assertIsEnabled()
        onNodeWithTag("deck-menu-export").assertIsDisplayed().assertIsEnabled()
        onNodeWithTag("deck-menu-delete").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun desktopCreateDeckControlCreatesNamedDeckInsteadOfOpeningAdd() = runComposeUiTest {
        val created = AtomicReference<String?>(null)
        setContent {
            KelmaTheme {
                DesktopDeckListScreen(
                    decks = emptyList(),
                    signedIn = false,
                    syncing = false,
                    syncMessage = null,
                    syncMessageIsError = false,
                    summary = "",
                    localCardCount = 0,
                    canUndo = false,
                    onUndo = {},
                    onAdd = {},
                    onCreateDeck = { name -> created.set(name); null },
                    deckManagement = DeckManagementActions(
                        onAddCards = {},
                        onBrowseCards = {},
                        onOptions = {},
                        onExport = {},
                        onRename = { _, _ -> null },
                        onDelete = { null },
                    ),
                    onOpenDeck = {},
                    onSignIn = {},
                    onSync = {},
                )
            }
        }

        onNodeWithText("Create Card").assertDoesNotExist()
        onNodeWithText("Create Deck").performClick()
        onNodeWithText("Create deck").assertIsDisplayed()
        onNodeWithTag("create-deck-name").performTextInput("Languages :: Verbs")
        onNodeWithText("Create", useUnmergedTree = true).performClick()
        waitUntil { created.get() != null }

        assertEquals("Languages::Verbs", created.get())
        onNodeWithText("Create deck").assertDoesNotExist()
    }

    @Test
    fun oneGearAboveTheListManagesEveryDeckAndRowsHaveNone() = runComposeUiTest {
        val optioned = AtomicReference<String?>(null)
        var decks by mutableStateOf(
            listOf("French", "French::Verbs").map { DeckSummary(it, it, emptyList(), 0, 0, 0) },
        )
        setContent {
            KelmaTheme {
                DesktopDeckListScreen(
                    decks = decks,
                    signedIn = false,
                    syncing = false,
                    syncMessage = null,
                    syncMessageIsError = false,
                    summary = "",
                    localCardCount = 0,
                    canUndo = false,
                    onUndo = {},
                    onAdd = {},
                    onCreateDeck = { null },
                    deckManagement = DeckManagementActions(
                        onAddCards = {},
                        onBrowseCards = {},
                        onOptions = { optioned.set(it) },
                        onExport = {},
                        onRename = { _, _ -> null },
                        onDelete = { null },
                    ),
                    onOpenDeck = {},
                    onSignIn = {},
                    onSync = {},
                )
            }
        }

        onNodeWithContentDescription("Deck options for French").assertDoesNotExist()
        onNodeWithTag("deck-gear").performClick()
        onNodeWithText("Choose a deck").assertIsDisplayed()
        onNodeWithTag("deck-gear-choose-French::Verbs").performClick()
        onNodeWithText("French › Verbs").assertIsDisplayed()
        onNodeWithTag("deck-gear-back").performClick()
        onNodeWithTag("deck-gear-choose-French").performClick()
        onNodeWithTag("deck-menu-options").performClick()
        assertEquals("French", optioned.get())

        decks = decks.take(1)
        waitForIdle()
        onNodeWithTag("deck-gear").performClick()
        onNodeWithText("Choose a deck").assertDoesNotExist()
        onNodeWithTag("deck-menu-options").assertIsDisplayed()
    }
}

/** Opens the deck list's ⚙ and chooses [deckName]. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.chooseDeck(deckName: String) {
    onNodeWithTag("deck-gear").performClick()
    onNodeWithTag("deck-gear-choose-$deckName").performClick()
}
