package tech.kelma.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The time a review records covers the whole card: question and answer side. It used to restart when the
 * answer was shown, so every review recorded only the answer side and "Studied N cards in X minutes"
 * came out far shorter than the review round timer.
 */
@OptIn(ExperimentalTestApi::class)
class ReviewTimeRecordingUiTest {
    @Test
    fun recordedTimeIncludesTheQuestionSide() = runComposeUiTest {
        var now = 1_000_000L
        val durations = Collections.synchronizedList(mutableListOf<Long>())
        val cards = listOf(ReviewCard(1, "first front", "first back"), ReviewCard(2, "second front", "second back"))
        setContent {
            KelmaTheme {
                ReviewScreen(
                    deck = DeckSummary("Timing", "Timing", cards, 2, 0, 0),
                    syncing = false,
                    canUndo = false,
                    options = DeckOptions(autoplayAudio = false),
                    onSync = {},
                    onCardReviewed = { cardId, _, duration ->
                        durations += duration
                        reviewedSchedule(cardId, now)
                    },
                    onUndo = { null },
                    onBack = {},
                    clock = { now },
                )
            }
        }
        waitForIdle()

        answer(questionMillis = 7_000, answerMillis = 3_000) { now += it }
        waitUntil(timeoutMillis = 5_000) { durations.size == 1 }
        answer(questionMillis = 4_000, answerMillis = 1_500) { now += it }
        waitUntil(timeoutMillis = 5_000) { durations.size == 2 }

        assertEquals(listOf(10_000L, 5_500L), durations.toList())
    }

    private fun androidx.compose.ui.test.ComposeUiTest.answer(
        questionMillis: Long,
        answerMillis: Long,
        advance: (Long) -> Unit,
    ) {
        advance(questionMillis)
        onRoot().performKeyInput { keyDown(Key.Spacebar); keyUp(Key.Spacebar) }
        waitForIdle()
        advance(answerMillis)
        onRoot().performKeyInput { keyDown(Key.Three); keyUp(Key.Three) }
    }
}

private fun reviewedSchedule(cardId: Long, nowMillis: Long) = LocalCardSchedule(
    cardId = cardId,
    phase = ReviewPhase.Review,
    dueAtMillis = nowMillis + MillisPerDay,
    stability = 1.0,
    difficulty = 5.0,
    scheduledDays = 1,
    repetitions = 1,
    lapses = 0,
    lastReviewAtMillis = nowMillis,
)
