package tech.kelma.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ReviewFinishedCountUiTest {
    @Test
    fun phonesShowTheCountBesideTheRoundTimerOppositeTheCardTimer() = runComposeUiTest {
        val now = currentEpochMillis()
        setContent {
            KelmaTheme {
                MobileReviewControls(
                    showingAnswer = false,
                    savingReview = false,
                    ratingIntervals = emptyMap(),
                    answerTimer = AnswerTimerSpec(now - 5_000, 60_000, now - 125_000, finishedCards = 12),
                    onReveal = {},
                    onRate = {},
                )
            }
        }
        val round = onNodeWithTag("review-round-timer").assertIsDisplayed().getUnclippedBoundsInRoot()
        val done = onNodeWithTag("review-finished-count").assertIsDisplayed().getUnclippedBoundsInRoot()
        val card = onNodeWithTag("review-answer-timer").assertIsDisplayed().getUnclippedBoundsInRoot()
        onNodeWithText("12 done").assertIsDisplayed()
        assertTrue(round.right < done.left && done.right < card.left, "round timer, count, then card timer")
        val description = onNodeWithTag("review-finished-count").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString()
        assertEquals("12 cards finished for today in this review", description)
    }

    @Test
    fun theDesktopFooterShowsTheCountWithoutTheRoundTimer() = runComposeUiTest {
        val now = currentEpochMillis()
        setContent {
            KelmaTheme {
                DesktopReviewFooter(
                    deck = DeckSummary("Deck", "Deck", emptyList(), 1, 0, 0),
                    showingAnswer = false,
                    savingReview = false,
                    canUndo = false,
                    ratingIntervals = emptyMap(),
                    answerTimer = AnswerTimerSpec(now - 3_000, 60_000, finishedCards = 1),
                    onReveal = {},
                    onRate = {},
                    onUndo = {},
                )
            }
        }
        onNodeWithTag("review-round-timer").assertDoesNotExist()
        val done = onNodeWithText("1 done").assertIsDisplayed().getUnclippedBoundsInRoot()
        val card = onNodeWithTag("review-answer-timer").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(done.right < card.left)
    }

    @Test
    fun theDecksDayDoneSitsBesideTheCountAndFillsAsCardsAreFinished() = runComposeUiTest {
        val cards = listOf(ReviewCard(1, "first front", "first back"), ReviewCard(2, "second front", "second back"))
        val reported = mutableListOf<ReviewStreak>()
        setContent {
            KelmaTheme {
                ReviewScreen(
                    deck = DeckSummary("Done", "Done", cards, 2, 0, 0),
                    syncing = false,
                    canUndo = false,
                    options = DeckOptions(autoplayAudio = false),
                    onSync = {},
                    onCardReviewed = { cardId, _, _ -> tomorrow(cardId) },
                    onUndo = { null },
                    onBack = {},
                    today = ReviewStreak(todayCards = 10, todayCardsDone = 3),
                    onDayDone = { reported += it },
                )
            }
        }
        val done = onNodeWithText("0 done").assertIsDisplayed().getUnclippedBoundsInRoot()
        val day = onNodeWithTag("review-day-done").assertIsDisplayed().getUnclippedBoundsInRoot()
        onNodeWithContentDescription("30% of today done").assertIsDisplayed()
        assertTrue(done.right < day.left, "the day's share right after the count")
        onRoot().performKeyInput { keyDown(Key.Spacebar); keyUp(Key.Spacebar) }
        waitForIdle()
        onRoot().performKeyInput { keyDown(Key.Three); keyUp(Key.Three) }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithContentDescription("40% of today done").fetchSemanticsNodes().size == 1
        }
        assertEquals(4, reported.last().todayCardsDone, "the deck list gets the day as it stands")
    }

    @Test
    fun theReviewerCountsAFinishedCardAndHidesTheCountWhenItIsOff() = runComposeUiTest {
        val cards = listOf(ReviewCard(1, "first front", "first back"), ReviewCard(2, "second front", "second back"))
        try {
            setContent {
                KelmaTheme {
                    ReviewScreen(
                        deck = DeckSummary("Done", "Done", cards, 2, 0, 0),
                        syncing = false,
                        canUndo = false,
                        options = DeckOptions(autoplayAudio = false),
                        onSync = {},
                        onCardReviewed = { cardId, _, _ -> tomorrow(cardId) },
                        onUndo = { null },
                        onBack = {},
                    )
                }
            }
            onNodeWithText("0 done").assertIsDisplayed()
            onRoot().performKeyInput { keyDown(Key.Spacebar); keyUp(Key.Spacebar) }
            waitForIdle()
            onRoot().performKeyInput { keyDown(Key.Three); keyUp(Key.Three) }
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextCount("1 done") == 1 }

            KelmaReviewFinishedCountState.enabled = false
            waitForIdle()
            onNodeWithTag("review-finished-count").assertDoesNotExist()
        } finally {
            KelmaReviewFinishedCountState.enabled = true
        }
    }

    @Test
    fun theAppearanceSwitchTurnsTheCountOffAndSavesTheChoice() = runComposeUiTest {
        val saved = mutableListOf<Boolean>()
        KelmaReviewFinishedCountState.enabled = true
        KelmaReviewFinishedCountState.save = { saved += it }
        try {
            setContent { KelmaTheme { ReviewFinishedCountOption(desktop = true) } }
            onNodeWithText("Cards done this review").assertIsDisplayed()
            onNodeWithTag("review-finished-count-option").assertIsOn().performClick()
            onNodeWithTag("review-finished-count-option").assertIsOff()
            assertEquals(false, KelmaReviewFinishedCountState.enabled)
            assertEquals(listOf(false), saved)
        } finally {
            KelmaReviewFinishedCountState.enabled = true
            KelmaReviewFinishedCountState.save = null
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}

private fun tomorrow(cardId: Long): LocalCardSchedule {
    val now = currentEpochMillis()
    return LocalCardSchedule(
        cardId = cardId,
        phase = ReviewPhase.Review,
        dueAtMillis = now + 2 * MillisPerDay,
        stability = 2.0,
        difficulty = 5.0,
        scheduledDays = 2,
        repetitions = 1,
        lapses = 0,
        lastReviewAtMillis = now,
    )
}
