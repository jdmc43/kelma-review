package tech.kelma.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Flipping an account switch or saving doesn't reload Options: the switch moves at once, the page stays where it
 * was scrolled, and what the learner hasn't saved yet (or what Save said) stays.
 */
@OptIn(ExperimentalTestApi::class)
class OptionsKeepPlaceUiTest {
    @Test
    fun anAccountSwitchMovesAtOnceAndKeepsThePlaceAndTheDraft() = runComposeUiTest {
        val applied = CompletableDeferred<Unit>()
        var profile by mutableStateOf(Fsrs7Account(spacedRetries = true))
        var options by mutableStateOf(mapOf("French" to DeckOptions(newCardsPerDay = 20)))
        setContent {
            KelmaTheme {
                DesktopOptionsScreen(
                    deckNames = listOf("French"),
                    optionsByDeck = options,
                    syncing = false,
                    schedulerProfile = profile,
                    signedIn = true,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onSync = {},
                    onSave = { _, _ -> null },
                    schedulerSwitch = SchedulerSwitchActions(
                        setSpacedRetries = { on ->
                            applied.await()
                            // As the app does: the account's setting and its time in every deck's options change.
                            profile = Fsrs7Account(spacedRetries = on)
                            options = options.mapValues { it.value.copy(spacedRetriesSinceMillis = 1L) }
                            "changed"
                        },
                    ),
                )
            }
        }
        onNodeWithTag("options-new-limit").performTextClearance()
        onNodeWithTag("options-new-limit").performTextInput("35")
        onNodeWithTag("scheduler-spaced-retries").performScrollTo().assertIsOn()
        val before = onNodeWithTag("scheduler-spaced-retries").fetchSemanticsNode().boundsInRoot

        onNodeWithTag("scheduler-spaced-retries").performClick()
        onNodeWithTag("scheduler-spaced-retries").assertIsOff() // before the account has applied it
        applied.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllText("changed") }

        onNodeWithTag("scheduler-spaced-retries").assertIsOff()
        assertEquals(before, onNodeWithTag("scheduler-spaced-retries").fetchSemanticsNode().boundsInRoot)
        onNodeWithTag("options-new-limit").performScrollTo()
        onNodeWithText("35").assertIsDisplayed()
    }

    @Test
    fun savingKeepsThePlaceAndSaysSo() = runComposeUiTest {
        var options by mutableStateOf(mapOf("French" to DeckOptions(newCardsPerDay = 20)))
        setContent {
            KelmaTheme {
                DesktopOptionsScreen(
                    deckNames = listOf("French"),
                    optionsByDeck = options,
                    syncing = false,
                    schedulerProfile = Fsrs7Account(spacedRetries = true),
                    signedIn = true,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onSync = {},
                    onSave = { deck, saved -> options = options + (deck to saved); null },
                )
            }
        }
        onNodeWithTag("options-confirm-undo").performScrollTo().performClick()
        val before = onNodeWithTag("options-confirm-undo").fetchSemanticsNode().boundsInRoot
        onNodeWithTag("options-save").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllText("Options saved on this device") }
        assertEquals(before, onNodeWithTag("options-confirm-undo").fetchSemanticsNode().boundsInRoot)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllText(text: String): Boolean =
        onAllNodes(androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
}

private fun Fsrs7Account(spacedRetries: Boolean) = SchedulerProfileState(
    local = LocalSchedulerProfile(
        1,
        SchedulerProfileSettings.NewCollection.copy(enableSpacedRetries = spacedRetries),
        0,
    ),
)
