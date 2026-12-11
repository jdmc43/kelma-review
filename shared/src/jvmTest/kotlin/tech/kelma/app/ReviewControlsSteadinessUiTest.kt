package tech.kelma.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/** The reviewer's controls never resize or swap out what is around them between card sides. */
@OptIn(ExperimentalTestApi::class)
class ReviewControlsSteadinessUiTest {
    @Test
    fun phoneControlsKeepOneHeightOnBothSidesAndWhileSaving() = runComposeUiTest {
        var showingAnswer by mutableStateOf(false)
        var saving by mutableStateOf(false)
        setContent {
            KelmaTheme {
                Box(Modifier.width(390.dp).testTag("controls")) {
                    MobileReviewControls(
                        showingAnswer = showingAnswer,
                        savingReview = saving,
                        // The question side has no intervals yet; the answer side has them.
                        ratingIntervals = if (showingAnswer) Rating.entries.associateWith { "1d" } else emptyMap(),
                        onReveal = {},
                        onRate = {},
                    )
                }
            }
        }

        onNodeWithText("Show answer").assertExists()
        onNodeWithText(Rating.Good.label).assertDoesNotExist()
        val question = onNodeWithTag("controls").getBoundsInRoot()

        showingAnswer = true
        waitForIdle()
        onNodeWithText(Rating.Good.label).assertExists()
        onNodeWithText("Show answer").assertDoesNotExist()
        assertEquals(question, onNodeWithTag("controls").getBoundsInRoot())

        // Saving an answer keeps the same controls in place (no "Working…" swap).
        saving = true
        waitForIdle()
        onNodeWithText(Rating.Good.label).assertExists()
        assertEquals(question, onNodeWithTag("controls").getBoundsInRoot())
    }

    @Test
    fun desktopFooterKeepsUndoAndTheAnswerButtonsWhileSaving() = runComposeUiTest {
        var saving by mutableStateOf(false)
        setContent {
            KelmaTheme {
                Box(Modifier.width(1000.dp)) {
                    DesktopReviewFooter(
                        deck = DeckSummary("Deck", "Deck", emptyList(), 1, 2, 3),
                        showingAnswer = true,
                        savingReview = saving,
                        canUndo = true,
                        ratingIntervals = Rating.entries.associateWith { "1d" },
                        onReveal = {},
                        onRate = {},
                        onUndo = {},
                    )
                }
            }
        }

        onNodeWithText("Undo").assertExists()
        saving = true
        waitForIdle()
        onNodeWithText("Undo").assertExists()
        onNodeWithText(Rating.Good.label).assertExists()
        onNodeWithText("Working…").assertDoesNotExist()
    }
}
