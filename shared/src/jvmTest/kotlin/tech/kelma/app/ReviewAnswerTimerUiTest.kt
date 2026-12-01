package tech.kelma.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ReviewAnswerTimerUiTest {
    @Test
    fun aCardLeftOpenStopsAtTheMaximumAnswerTimeAndSaysSo() = runComposeUiTest {
        setContent {
            KelmaTheme {
                ReviewAnswerTimer(
                    startedAtMillis = currentEpochMillis() - 90_000,
                    maximumMillis = 60_000,
                    color = KelmaColors.TextPrimary,
                    fontSize = 15.sp,
                )
            }
        }
        onNodeWithText("1:00").assertIsDisplayed()
        val description = onNodeWithTag("review-answer-timer").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString()
        assertTrue(description.contains("the most a review records"), description)
    }

    @Test
    fun theMobileControlsShowTheTimerAboveTheButtons() = runComposeUiTest {
        setContent {
            KelmaTheme {
                MobileReviewControls(
                    showingAnswer = false,
                    savingReview = false,
                    ratingIntervals = emptyMap(),
                    answerTimer = AnswerTimerSpec(currentEpochMillis() - 7_000, 60_000),
                    onReveal = {},
                    onRate = {},
                )
            }
        }
        onNodeWithTag("review-answer-timer").assertIsDisplayed()
        onNodeWithText("Show answer").assertIsDisplayed()
        onNodeWithTag("review-round-timer").assertDoesNotExist()
    }

    @Test
    fun theReviewRoundTimeSitsOnTheLeftAndTheCardTimeOnTheRight() = runComposeUiTest {
        val now = currentEpochMillis()
        setContent {
            KelmaTheme {
                MobileReviewControls(
                    showingAnswer = true,
                    savingReview = false,
                    ratingIntervals = emptyMap(),
                    answerTimer = AnswerTimerSpec(now - 5_000, 60_000, roundStartedAtMillis = now - 125_000),
                    onReveal = {},
                    onRate = {},
                )
            }
        }
        val round = onNodeWithTag("review-round-timer").assertIsDisplayed().getUnclippedBoundsInRoot()
        val card = onNodeWithTag("review-answer-timer").assertIsDisplayed().getUnclippedBoundsInRoot()
        onNodeWithText("2:05").assertIsDisplayed()
        onNodeWithText("0:05").assertIsDisplayed()
        assertTrue(round.right < card.left, "round timer is left of the card timer")
        val description = onNodeWithTag("review-round-timer").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString()
        assertTrue(description.startsWith("Time in this review"), description)
    }

    @Test
    fun theDesktopFooterShowsTheRoundTimeOppositeTheCardTime() = runComposeUiTest {
        val now = currentEpochMillis()
        setContent {
            KelmaTheme {
                DesktopReviewFooter(
                    deck = DeckSummary("Deck", "Deck", emptyList(), 1, 0, 0),
                    showingAnswer = false,
                    savingReview = false,
                    canUndo = false,
                    ratingIntervals = emptyMap(),
                    answerTimer = AnswerTimerSpec(now - 3_000, 60_000, roundStartedAtMillis = now - 3_725_000),
                    onReveal = {},
                    onRate = {},
                    onUndo = {},
                )
            }
        }
        val round = onNodeWithTag("review-round-timer").assertIsDisplayed().getUnclippedBoundsInRoot()
        val card = onNodeWithTag("review-answer-timer").assertIsDisplayed().getUnclippedBoundsInRoot()
        onNodeWithText("1:02:05").assertIsDisplayed()
        assertTrue(round.right < card.left)
    }

    @Test
    fun theAppearanceSwitchTurnsTheRoundTimerOffAndSavesTheChoice() = runComposeUiTest {
        val saved = mutableListOf<Boolean>()
        KelmaReviewRoundTimerState.enabled = true
        KelmaReviewRoundTimerState.save = { saved += it }
        try {
            setContent { KelmaTheme { ReviewRoundTimerOption(desktop = false) } }
            onNodeWithTag("review-round-timer-option").assertIsOn().performClick()
            onNodeWithTag("review-round-timer-option").assertIsOff()
            assertEquals(false, KelmaReviewRoundTimerState.enabled)
            assertEquals(listOf(false), saved)
        } finally {
            KelmaReviewRoundTimerState.enabled = true
            KelmaReviewRoundTimerState.save = null
        }
    }
}
