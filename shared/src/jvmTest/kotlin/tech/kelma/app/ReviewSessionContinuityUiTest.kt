package tech.kelma.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test

/**
 * A reloaded review snapshot (after an undo, a note edit or delete) carries an equal but new study-day
 * policy and deck, and the review must carry on. In the desktop app the session was keyed on the policy
 * object and restarted on undo ("N done" went back to 0 and the undone card was not shown again); it is now
 * keyed on the policy's values. This harness did not reproduce the app's instance comparison, so this test
 * guards the behaviour rather than reproducing the old failure; the app was checked by hand.
 */
@OptIn(ExperimentalTestApi::class)
class ReviewSessionContinuityUiTest {
    @Test
    fun anEqualReloadedPolicyKeepsTheReviewSession() = runComposeUiTest {
        val policy = AccountStudyDayPolicy(version = 5, timezoneId = "America/New_York", dayStartHour = 4)
        var snapshot by mutableStateOf(LocalReviewSnapshot(studyDayPolicy = policy))
        val cards = listOf(ReviewCard(1, "first front", "first back"), ReviewCard(2, "second front", "second back"))
        var deck by mutableStateOf(DeckSummary("Keep", "Keep", cards, 2, 0, 0))
        setContent { KelmaTheme { ReviewHost(deck, snapshot) } }
        onRoot().performKeyInput { keyDown(Key.Spacebar); keyUp(Key.Spacebar) }
        waitForIdle()
        onRoot().performKeyInput { keyDown(Key.Three); keyUp(Key.Three) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("1 done")).fetchSemanticsNodes().isNotEmpty() }

        // As after an undo: a reloaded snapshot with an equal, newly loaded policy.
        snapshot = LocalReviewSnapshot(studyDayPolicy = policy.copy())
        deck = DeckSummary("Keep", "Keep", cards.toList(), 2, 0, 1)
        waitForIdle()

        onNodeWithText("1 done").assertIsDisplayed()
        onNodeWithText("second front").assertIsDisplayed()
    }
}

// Passes the snapshot's policy the way the app does (AppContent reads localReviews.studyDayPolicy).
@androidx.compose.runtime.Composable
private fun ReviewHost(deck: DeckSummary, snapshot: LocalReviewSnapshot) {
    ReviewScreen(
        deck = deck,
        syncing = false,
        canUndo = false,
        options = DeckOptions(autoplayAudio = false),
        schedules = snapshot.schedules,
        studyDayPolicy = snapshot.studyDayPolicy,
        onSync = {},
        onCardReviewed = { cardId, _, _ -> dueLater(cardId) },
        onUndo = { null },
        onBack = {},
    )
}

private fun dueLater(cardId: Long): LocalCardSchedule {
    val now = currentEpochMillis()
    return LocalCardSchedule(
        cardId = cardId,
        phase = ReviewPhase.Review,
        dueAtMillis = now + 3 * MillisPerDay,
        stability = 3.0,
        difficulty = 5.0,
        scheduledDays = 3,
        repetitions = 1,
        lapses = 0,
        lastReviewAtMillis = now,
    )
}
