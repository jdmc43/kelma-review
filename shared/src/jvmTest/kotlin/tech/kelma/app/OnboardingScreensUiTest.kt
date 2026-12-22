package tech.kelma.app

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class OnboardingScreensUiTest {
    @Test
    fun firstRunAsksOneQuestionAndTheAnkiPathOffersAFileOrTheAddOn() = runComposeUiTest {
        val chosen = mutableListOf<String>()
        setContent {
            KelmaTheme {
                FirstRunScreen(
                    FirstRunActions(
                        onLanguage = { chosen += "language" },
                        onNew = { chosen += "new" },
                        onImmersion = { chosen += "immersion" },
                        onAnkiImport = { chosen += "anki-import" },
                        onAnkiAddon = { chosen += "anki-addon" },
                        onSkip = { chosen += "skip" },
                    ),
                )
            }
        }
        onNodeWithText("How do you want to start?").assertIsDisplayed()
        onNodeWithTag("first-run-language").performClick()
        onNodeWithTag("first-run-new").performClick()
        onNodeWithTag("first-run-immersion").performClick()
        onNodeWithTag("first-run-skip").performClick()
        onNodeWithTag("first-run-anki").performClick()
        onNodeWithText("Bring your Anki decks").assertIsDisplayed()
        onNodeWithTag("first-run-anki-import").performClick()
        onNodeWithTag("first-run-anki-addon").performClick()
        onNodeWithTag("first-run-get-addon").assertIsDisplayed()
        onNodeWithTag("first-run-back").performClick()
        onNodeWithText("How do you want to start?").assertIsDisplayed()
        assertEquals(listOf("language", "new", "immersion", "skip", "anki-import", "anki-addon"), chosen)
    }

    @Test
    fun aTipShowsTheFirstTimeItsFeatureAppearsAndNeverAgain() = runComposeUiTest {
        val host = AtomicReference<OnboardingHost>()
        var screen by mutableStateOf(1)
        setContent {
            val onboarding = rememberTestOnboarding().also(host::set)
            CompositionLocalProvider(LocalOnboarding provides onboarding) {
                KelmaTheme {
                    Column {
                        Button(onClick = { screen++ }) { Text("Next screen") }
                        // A new screen each time: the tip's feature appears again.
                        if (screen % 2 == 1) KelmaTip(Tip.BrowseSearch) else Text("Elsewhere")
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { host.get()?.loaded == true }
        onNodeWithTag("tip-browse-search").assertIsDisplayed()
        onNodeWithText(Tip.BrowseSearch.text).assertIsDisplayed()
        waitUntil(timeoutMillis = 5_000) { host.get().state.tipSeen(Tip.BrowseSearch) }
        onNodeWithTag("tip-browse-search-dismiss").performClick()
        onNodeWithTag("tip-browse-search").assertDoesNotExist()
        screen = 2
        waitForIdle()
        screen = 3
        waitForIdle()
        onNodeWithTag("tip-browse-search").assertDoesNotExist()

        host.get().resetTips()
        screen = 4
        waitForIdle()
        screen = 5
        waitForIdle()
        onNodeWithTag("tip-browse-search").assertIsDisplayed()
    }

    @Test
    fun aTipSeenOnAnotherDeviceNeverShowsAndNothingShowsWithoutOnboarding() = runComposeUiTest {
        setContent {
            val onboarding = rememberTestOnboarding(mapOf(OnboardingKeys.tip(Tip.DeckGear) to JsonPrimitive(true)))
            Column {
                CompositionLocalProvider(LocalOnboarding provides onboarding) {
                    KelmaTheme { KelmaTip(Tip.DeckGear) }
                }
                KelmaTheme { KelmaTip(Tip.Waiting) }
            }
        }
        waitForIdle()
        onNodeWithTag("tip-deck-gear").assertDoesNotExist()
        onNodeWithTag("tip-waiting").assertDoesNotExist()
    }

    @Test
    fun theDeckListOffersImportCreateAndTheStarterDeckWhenEmpty() = runComposeUiTest {
        var decks by mutableStateOf(emptyList<DeckSummary>())
        val calls = mutableListOf<String>()
        setContent {
            KelmaTheme {
                DeckListScreen(
                    decks = decks,
                    signedIn = false,
                    activeAccountUsername = null,
                    syncing = false,
                    syncMessage = null,
                    syncMessageIsError = false,
                    studiedToday = 0,
                    localCardCount = 0,
                    canUndo = false,
                    onUndo = {},
                    onAdd = {},
                    onCreateDeck = { null },
                    deckManagement = DeckManagementActions({}, {}, {}, {}, { _, _ -> null }, { null }),
                    onBrowse = {},
                    onOptions = {},
                    onImportFile = { calls += "import" },
                    onExportCollection = {},
                    onOpenDeck = {},
                    onSignIn = {},
                    onSync = {},
                    onOpenSync = {},
                    onSwitchAccount = {},
                    onSignOut = {},
                    onRemoveFromDevice = {},
                    onDeleteKelmaAccount = {},
                    studyPaceMillis = 10_000,
                    onHelp = { calls += "help" },
                    onTryStarterDeck = { calls += "starter" },
                )
            }
        }
        onNodeWithTag("empty-deck-list").assertIsDisplayed()
        onNodeWithTag("empty-deck-list-import").performClick()
        onNodeWithTag("empty-deck-list-starter").performClick()
        onNodeWithTag("empty-deck-list-create").performClick()
        onNodeWithText("Create deck").assertIsDisplayed()
        onNodeWithText("Cancel").performClick()
        onNodeWithTag("deck-list-help").performClick()
        assertEquals(listOf("import", "starter", "help"), calls)

        decks = listOf(
            DeckSummary("French", "French", emptyList(), newCount = 10, learningCount = 6, dueCount = 30),
            DeckSummary("French::Verbs", "French::Verbs", emptyList(), newCount = 2, learningCount = 0, dueCount = 5),
        )
        waitForIdle()
        onNodeWithTag("empty-deck-list").assertDoesNotExist()
        onNodeWithText("Study 46 cards · about 8 min").assertIsDisplayed()
    }

    @Test
    fun helpOffersTheWaysInTheGuidedReviewTipsAndTheAssistant() = runComposeUiTest {
        val calls = mutableListOf<String>()
        var open by mutableStateOf(true)
        setContent {
            KelmaTheme {
                if (open) {
                    HelpDialog(
                        HelpActions(
                            onStartQuestion = { calls += "start" },
                            onGuidedReview = { calls += "tour" },
                            onShowTipsAgain = { calls += "tips" },
                            onAddStarterDeck = { calls += "starter" },
                            onAskAssistant = { calls += "assistant" },
                        ),
                        onDismiss = { open = false },
                    )
                }
            }
        }
        for (tag in listOf("help-assistant", "help-guided-review", "help-starter-deck", "help-start", "help-tips")) {
            open = true
            waitForIdle()
            onNodeWithTag(tag).performClick()
            waitForIdle()
            assertTrue(!open, "$tag closes Help")
        }
        assertEquals(listOf("assistant", "tour", "starter", "start", "tips"), calls)
    }
}
