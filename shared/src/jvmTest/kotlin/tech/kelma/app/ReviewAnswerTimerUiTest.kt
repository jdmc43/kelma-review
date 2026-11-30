package tech.kelma.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.sp
import kotlin.test.Test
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
    }
}
