package tech.kelma.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals

/** Basic options show daily limits, how much to remember, appearance and audio; the rest is one switch away. */
@OptIn(ExperimentalTestApi::class)
class BasicAdvancedOptionsUiTest {
    private val custom = DeckOptions(
        learningStepsMinutes = listOf(2, 20),
        buryNewSiblings = true,
        maximumIntervalDays = 400,
        schedulerAlgorithm = SchedulerAlgorithm.Fsrs6,
    )

    @Test
    fun desktopBasicOptionsHideTheSchedulerAndKeepHiddenValuesWhenSaving() = runComposeUiTest {
        val saved = AtomicReference<DeckOptions?>(null)
        var advanced by mutableStateOf(false)
        setContent {
            KelmaTheme {
                DesktopOptionsScreen(
                    deckNames = listOf("French"),
                    optionsByDeck = mapOf("French" to custom),
                    syncing = false,
                    signedIn = true,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onSync = {},
                    onSave = { _, options -> saved.set(options); null },
                    showAdvanced = advanced,
                    onShowAdvancedChange = { advanced = it },
                )
            }
        }
        onNodeWithText("Show advanced options").assertIsDisplayed()
        onNodeWithText(AdvancedOptionsSummary).assertIsDisplayed()
        onNodeWithTag("options-new-limit").assertIsDisplayed()
        onNodeWithTag("options-retention").assertIsDisplayed()
        onNodeWithText("Automatically play audio").assertIsDisplayed()
        onNodeWithText("Color scheme").assertIsDisplayed()
        for (hidden in listOf("Learning steps", "FSRS parameters", "PRESETS", "BURYING", "ACCOUNT STUDY DAY")) {
            onNodeWithText(hidden).assertDoesNotExist()
        }
        // Note types are in Add, beside Add, in every mode.
        onNodeWithText("Note types").assertDoesNotExist()

        onNodeWithTag("options-new-limit").performTextClearance()
        onNodeWithTag("options-new-limit").performTextInput("12")
        onNodeWithTag("options-save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.get() != null }
        assertEquals(custom.copy(newCardsPerDay = 12), saved.get(), "options the basic view doesn't show are kept")

        onNodeWithTag("options-show-advanced").performClick()
        waitForIdle()
        onNodeWithText("Learning steps").performScrollTo().assertIsDisplayed()
        onNodeWithText("Presets").performScrollTo().assertIsDisplayed()
        onNodeWithText("Note types").assertDoesNotExist()
        onNodeWithText("Every option is shown.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun phoneBasicOptionsAndTheSwitch() = runComposeUiTest {
        val saved = AtomicReference<DeckOptions?>(null)
        var advanced by mutableStateOf(false)
        setContent {
            KelmaTheme {
                MobileOptionsScreen(
                    deckNames = listOf("French"),
                    optionsByDeck = mapOf("French" to custom),
                    syncing = false,
                    initialDeckName = null,
                    onDecks = {},
                    onBrowse = {},
                    onAdd = {},
                    onSyncLog = {},
                    onSyncNow = {},
                    onSave = { _, options -> saved.set(options); null },
                    showAdvanced = advanced,
                    onShowAdvancedChange = { advanced = it },
                )
            }
        }
        onNodeWithTag("mobile-options-new-limit").assertIsDisplayed()
        onNodeWithTag("mobile-options-retention").performScrollTo().assertIsDisplayed()
        onNodeWithText("Learning steps").assertDoesNotExist()
        onNodeWithText("Note types").assertDoesNotExist()
        onNodeWithTag("mobile-options-autoplay").performScrollTo().performClick()
        onNodeWithTag("mobile-options-save").performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { saved.get() != null }
        assertEquals(custom.copy(autoplayAudio = !custom.autoplayAudio), saved.get())

        onNodeWithTag("options-show-advanced").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("Note types").assertDoesNotExist()
        onNodeWithText("Learning steps").performScrollTo().assertIsDisplayed()
    }
}
