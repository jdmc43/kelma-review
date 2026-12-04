package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test

/** Every setting says why one would change it and what's recommended, on desktop and phones. */
@OptIn(ExperimentalTestApi::class)
class OptionGuidesUiTest {
    private val shown = listOf(
        OptionGuides.NewCardsPerDay, OptionGuides.MaximumReviewsPerDay, OptionGuides.LearningSteps,
        OptionGuides.RelearningSteps, OptionGuides.NewCardGatherOrder, OptionGuides.ReviewSortOrder,
        OptionGuides.DesiredRetention, OptionGuides.MaximumInterval, OptionGuides.BuryNewSiblings,
        OptionGuides.Prerequisites, OptionGuides.AutoplayAudio, OptionGuides.MaximumAnswerSeconds,
        OptionGuides.ConfirmBeforeUndo, OptionGuides.StudyDay, OptionGuides.Presets, OptionGuides.Scheduler,
    )

    @Test
    fun desktopOptionsExplainEverySetting() = runComposeUiTest {
        setContent {
            KelmaTheme {
                DesktopOptionsScreen(
                    deckNames = listOf("French"),
                    optionsByDeck = mapOf("French" to DeckOptions()),
                    syncing = false,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onSync = {},
                    onSave = { _, _ -> null },
                )
            }
        }
        shown.forEach { onNodeWithText(it.text).performScrollTo().assertIsDisplayed() }
        onNodeWithTag("options-review-sort-order").performScrollTo().performClick()
        onNodeWithText("Due date, then random (recommended)").assertIsDisplayed()
    }

    @Test
    fun phoneOptionsExplainEverySetting() = runComposeUiTest {
        setContent {
            KelmaTheme {
                MobileOptionsScreen(
                    deckNames = listOf("French"),
                    optionsByDeck = mapOf("French" to DeckOptions()),
                    syncing = false,
                    initialDeckName = null,
                    onDecks = {},
                    onBrowse = {},
                    onAdd = {},
                    onSyncLog = {},
                    onSyncNow = {},
                    onSave = { _, _ -> null },
                )
            }
        }
        shown.forEach { onNodeWithText(it.text, substring = true).performScrollTo().assertIsDisplayed() }
        onNodeWithTag("mobile-options-new-gather-order").performScrollTo().performClick()
        onNodeWithText("Deck (recommended)").assertIsDisplayed()
    }
}
