package tech.kelma.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** The guided first review runs on the real reviewer: each step explains what is on screen and never blocks it. */
@OptIn(ExperimentalTestApi::class)
class GuidedReviewUiTest {
    private val cards = (1L..7L).map { ReviewCard(it, "front $it", "back $it") }

    @Test
    fun desktopWalkThroughRevealRateDueUndoAndTheAssistant() = runComposeUiTest {
        val onboarding = guidedReview(desktopLayout = true)
        assertCoach(TourStep.Reveal)
        onNodeWithText("Show Answer").performClick()
        assertCoach(TourStep.Rate)
        onNodeWithText("Normal").performClick()
        assertCoach(TourStep.Due)
        onNodeWithTag("guided-review-next").performClick()
        assertCoach(TourStep.Undo)
        onNodeWithTag("guided-review-next").performClick()
        waitForIdle()
        onNodeWithTag("guided-review-assistant").assertDoesNotExist()
        repeat(GuidedReviewAssistantAfter - 1) {
            onNodeWithText("Show Answer").performClick()
            onNodeWithText("Normal").performClick()
            waitForIdle()
        }
        assertCoach(TourStep.Assistant)
        onNodeWithText("Try asking the assistant").assertIsDisplayed()
        onNodeWithTag("guided-review-next").performClick()
        waitForIdle()
        onNodeWithTag("guided-review-assistant").assertDoesNotExist()
        assertNull(onboarding.get().state.tourStep)
        assertFalse(onboarding.get().state.tourOn, "the tour is finished on every device of the account")
    }

    @Test
    fun phonesShowTheSameStepsAndSkipEndsTheTour() = runComposeUiTest {
        val onboarding = guidedReview(desktopLayout = false)
        assertCoach(TourStep.Reveal)
        onNodeWithText("tap Show answer to check yourself.", substring = true).assertIsDisplayed()
        onNodeWithText("Show answer").performClick()
        assertCoach(TourStep.Rate)
        onNodeWithTag("guided-review-skip").performClick()
        waitForIdle()
        onNodeWithTag("guided-review-rate").assertDoesNotExist()
        assertFalse(onboarding.get().state.tourOn)
        // Without the tour, the first answer shown explains the buttons once.
        onNodeWithTag("tip-answer-buttons").assertIsDisplayed()
        onNodeWithText("Slow still counts as remembered. Press Forgot only if you didn't recall it.").assertIsDisplayed()
        onNodeWithText("Normal").performClick()
        waitForIdle()
        onNodeWithText("front 2").assertIsDisplayed()
        assertEquals(setOf(TourStep.Reveal), onboarding.get().state.tourDone, "the reviewer kept working")
        onNodeWithText("Show answer").performClick()
        waitForIdle()
        onNodeWithTag("tip-answer-buttons").assertDoesNotExist()
    }

    private fun ComposeUiTest.assertCoach(step: TourStep) {
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("guided-review-${step.key}")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("guided-review-${step.key}").assertIsDisplayed()
    }

    private fun ComposeUiTest.guidedReview(desktopLayout: Boolean): AtomicReference<OnboardingHost> {
        val host = AtomicReference<OnboardingHost>()
        setContent {
            val onboarding = rememberTestOnboarding(TourRunning).also(host::set)
            var canUndo by remember { mutableStateOf(false) }
            CompositionLocalProvider(LocalOnboarding provides onboarding) {
                KelmaTheme {
                    ReviewScreen(
                        deck = DeckSummary("Starter deck", "Starter deck", cards, cards.size, 0, 0),
                        syncing = false,
                        canUndo = canUndo,
                        options = DeckOptions(autoplayAudio = false),
                        onSync = {},
                        onCardReviewed = { cardId, _, _ ->
                            canUndo = true
                            testSchedule(cardId)
                        },
                        onUndo = { null },
                        onBack = {},
                        desktopLayout = desktopLayout,
                    )
                }
            }
        }
        waitForIdle()
        return host
    }
}
