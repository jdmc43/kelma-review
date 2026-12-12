package tech.kelma.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

private fun SemanticsNode.texts(): List<String> =
    (if (SemanticsProperties.Text in config) config[SemanticsProperties.Text].map { it.text } else emptyList()) +
        children.flatMap { it.texts() }

@OptIn(ExperimentalTestApi::class)
class AnswerButtonsUiTest {
    private val deck = DeckSummary(
        "Deutsch", "Deutsch", emptyList(), newCount = 3, learningCount = 1, dueCount = 6,
        today = CardStageCounts(unreviewed = 3, inReview = 1, memorizing = 5, stable = 1),
    )
    private val intervals = mapOf(Rating.Again to "10m", Rating.Hard to "4d", Rating.Good to "9d", Rating.Easy to "24d")

    @Test
    fun eachAnswerShowsWhenTheCardComesBackAndItsNameOnDesktopAndPhones() = runComposeUiTest {
        var desktop by mutableStateOf(true)
        val rated = mutableListOf<Rating>()
        setContent {
            KelmaTheme {
                Box(Modifier.width(if (desktop) 1000.dp else 390.dp)) {
                    AnswerButtons(desktopLayout = desktop, ratingIntervals = intervals, onRate = { rated += it })
                }
            }
        }
        repeat(2) {
            Rating.entries.forEach { rating ->
                onNodeWithTag("answer-${rating.name.lowercase()}")
                    .assert(hasText(rating.label, substring = true))
                    .assert(hasText(intervals.getValue(rating), substring = true))
            }
            // The keys show on desktop only.
            val keys = onAllNodesWithText("4", useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(if (desktop) 1 else 0, keys.size)
            onNodeWithTag("answer-good").performClick()
            desktop = false
            waitForIdle()
        }
        assertEquals(listOf(Rating.Good, Rating.Good), rated)
    }

    @Test
    fun theButtonsKeepOneHeightBeforeAndAfterTheIntervalsAreKnown() = runComposeUiTest {
        var known by mutableStateOf(false)
        setContent {
            KelmaTheme {
                Box(Modifier.width(390.dp)) {
                    AnswerButtons(
                        desktopLayout = false,
                        ratingIntervals = if (known) intervals else emptyMap(),
                        onRate = {},
                    )
                }
            }
        }
        val before = onNodeWithTag("answer-again").getBoundsInRoot()
        known = true
        waitForIdle()
        onNodeWithTag("answer-again").assertHeightIsEqualTo(before.bottom - before.top)
    }

    @Test
    fun theReviewerCountsTodaysCardsByStageOnDesktopAndPhones() = runComposeUiTest {
        var desktop by mutableStateOf(true)
        setContent {
            KelmaTheme {
                if (desktop) {
                    Box(Modifier.width(1000.dp)) {
                        DesktopReviewFooter(
                            deck = deck, showingAnswer = true, savingReview = false, canUndo = true,
                            ratingIntervals = intervals, onReveal = {}, onRate = {}, onUndo = {},
                        )
                    }
                } else {
                    Box(Modifier.width(390.dp)) {
                        ReviewHeader(deck = deck, undoEnabled = true, onBack = {}, onUndo = {})
                    }
                }
            }
        }
        repeat(2) {
            val counts = onNodeWithTag("review-today", useUnmergedTree = true).fetchSemanticsNode().texts()
            assertEquals(listOf("3", "1", "5", "1"), counts.filter { it != " + " }, "desktop=$desktop")
            desktop = false
            waitForIdle()
        }
    }
}
