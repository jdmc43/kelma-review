package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals

/** A fourth Again that ends a learning run (policy v5) offers help with the card; a normal Again doesn't. */
@OptIn(ExperimentalTestApi::class)
class HardCardDialogUiTest {
    private fun schedule(phase: ReviewPhase) = LocalCardSchedule(
        cardId = 1, phase = phase, dueAtMillis = Long.MAX_VALUE / 2, stability = 0.2, difficulty = 7.0,
        scheduledDays = if (phase == ReviewPhase.Review) 1 else 0, repetitions = 4, lapses = 0,
        lastReviewAtMillis = 1_800_000_000_000L,
    )

    private fun ComposeUiTestContent(phase: ReviewPhase, suspended: AtomicLong) = @androidx.compose.runtime.Composable {
        KelmaTheme {
            ReviewScreen(
                deck = DeckSummary("Deck", "Deck", listOf(ReviewCard(1, "front", "back")), 1, 0, 0),
                syncing = false,
                canUndo = false,
                desktopLayout = true,
                onSync = {},
                onCardReviewed = { _, _, _ -> schedule(phase) },
                onCardSuspended = { id -> suspended.set(id); null },
                onUndo = { null },
                onBack = {},
            )
        }
    }

    @Test
    fun theFourthAgainOffersToEditSuspendOrSeeItTomorrow() = runComposeUiTest {
        val suspended = AtomicLong(0)
        setContent(ComposeUiTestContent(ReviewPhase.Review, suspended))
        onNodeWithText("Show Answer").performClick()
        onNodeWithText("Forgot").performClick()
        onNodeWithTag("hard-card-dialog").assertExists()
        onNodeWithText("This card is hard to learn right now").assertExists()
        onNodeWithTag("hard-card-suspend").performClick()
        waitUntil(timeoutMillis = 5_000) { suspended.get() == 1L }
        onNodeWithTag("hard-card-dialog").assertDoesNotExist()
        assertEquals(1L, suspended.get())
    }

    @Test
    fun anAgainThatKeepsTheCardInLearningShowsNothing() = runComposeUiTest {
        setContent(ComposeUiTestContent(ReviewPhase.Learning, AtomicLong(0)))
        onNodeWithText("Show Answer").performClick()
        onNodeWithText("Forgot").performClick()
        waitForIdle()
        onNodeWithTag("hard-card-dialog").assertDoesNotExist()
    }
}
