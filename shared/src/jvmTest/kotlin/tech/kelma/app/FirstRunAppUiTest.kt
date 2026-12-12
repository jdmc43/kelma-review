package tech.kelma.app

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes

/**
 * The whole app on a new install (its own empty home directory): "How do you want to start?", "I'm new to
 * flashcards", the starter deck in the reviewer with every step of the guided review, then the deck list's next
 * step and tips, basic and advanced Options, Browse and Help. Set KELMA_ONBOARDING_SCREENS to a directory to save
 * a screenshot of each state.
 */
// Generous: the whole app on a CI machine is slow (this test takes over a minute there, against 15 s on a laptop),
// and an answer is saved before the next card appears. Each wait is written out where it happens, so a timeout
// names the step.
private const val Wait = 60_000L

@OptIn(ExperimentalTestApi::class)
class FirstRunAppUiTest {
    @Test
    fun aNewLearnerGoesFromTheFirstQuestionThroughAGuidedFirstReview() = withNewInstall {
        setContent { App(externalPluginsEnabled = false) }
        waitUntil("first-run", Wait) { exists(hasTestTag("first-run")) }
        saveScreen("desktop-01-first-run")
        onNodeWithTag("first-run-anki").performClick()
        waitUntil("Bring your Anki decks", Wait) { exists(hasText("Bring your Anki decks")) }
        saveScreen("desktop-02-first-run-anki")
        onNodeWithTag("first-run-back").performClick()
        onNodeWithTag("first-run-new").performClick()

        waitUntil("guided-review-reveal", Wait) { exists(hasTestTag("guided-review-reveal")) }
        saveScreen("desktop-03-guided-reveal")
        waitUntil("Show Answer", Wait) { exists(hasText("Show Answer")) }
        onNodeWithText("Show Answer", useUnmergedTree = true).performClick()
        waitUntil("guided-review-rate", Wait) { exists(hasTestTag("guided-review-rate")) }
        saveScreen("desktop-04-guided-rate")
        onNodeWithText("Normal").performClick()
        waitUntil("guided-review-due", Wait) { exists(hasTestTag("guided-review-due")) }
        saveScreen("desktop-05-guided-due")
        onNodeWithTag("guided-review-next").performClick()
        waitUntil("guided-review-undo", Wait) { exists(hasTestTag("guided-review-undo")) }
        saveScreen("desktop-06-guided-undo")
        onNodeWithTag("guided-review-next").performClick()
        while (onAllNodes(hasTestTag("guided-review-assistant")).fetchSemanticsNodes().isEmpty()) answerGood()
        saveScreen("desktop-07-guided-assistant")
        onNodeWithTag("guided-review-ask").assertExists()
        onNodeWithTag("guided-review-next").performClick()
        waitForIdle()
        onNodeWithTag("guided-review-assistant").assertDoesNotExist()
        // After the tour, the reviewer's own first-time tips can show (typed answer, maths).
        for (card in 1..8) {
            waitForIdle()
            if (onAllNodes(hasTestTag("tip-typed-answer")).fetchSemanticsNodes().isNotEmpty()) {
                saveScreen("desktop-08-tip-typed-answer")
                break
            }
            if (onAllNodes(hasText("Show Answer"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) break
            answerGood()
        }

        onNodeWithText("Decks").performClick()
        waitUntil("deck-list-studied-today", Wait) { exists(hasTestTag("deck-list-studied-today")) }
        waitUntil("tip-deck-gear", Wait) { exists(hasTestTag("tip-deck-gear")) }
        saveScreen("desktop-09-deck-list-next-step")

        onNodeWithText("Options").performClick()
        waitUntil("options-show-advanced", Wait) { exists(hasTestTag("options-show-advanced")) }
        saveScreen("desktop-10-options-basic")
        onNodeWithTag("options-show-advanced").performClick()
        waitUntil("Learning steps", Wait) { exists(hasText("Learning steps")) }
        saveScreen("desktop-11-options-advanced")
        onNodeWithTag("tip-fsrs-switch").performScrollTo()
        saveScreen("desktop-12-tip-fsrs-switch")

        onNodeWithText("Browse").performClick()
        waitUntil("tip-browse-search", Wait) { exists(hasTestTag("tip-browse-search")) }
        saveScreen("desktop-13-tip-browse-search")

        onNode(hasText("Decks") and hasClickAction()).performClick() // the toolbar, not Browse's Decks list
        waitUntil("deck-list-help", Wait) { exists(hasTestTag("deck-list-help")) }
        onNodeWithTag("deck-list-help").performClick()
        waitUntil("help-dialog", Wait) { exists(hasTestTag("help-dialog")) }
        saveScreen("desktop-14-help")
        // Help's entries are covered by OnboardingScreensUiTest; opening the assistant here would read the
        // platform credential vault, which a Linux CI machine doesn't have.
        onNodeWithText("Close").performClick()
        waitUntil("Help closed", Wait) { !exists(hasTestTag("help-dialog")) }
    }

    private fun ComposeUiTest.exists(matcher: SemanticsMatcher): Boolean =
        onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Reveals the card on screen and answers Good, waiting for each control. */
    private fun ComposeUiTest.answerGood() {
        waitUntil("Show Answer", Wait) { exists(hasText("Show Answer")) }
        onNodeWithText("Show Answer", useUnmergedTree = true).performClick()
        waitUntil("Normal", Wait) { exists(hasText("Normal")) }
        onNodeWithText("Normal").performClick()
        waitForIdle()
    }

    private fun withNewInstall(block: suspend ComposeUiTest.() -> Unit) {
        val home = Files.createTempDirectory("kelma-first-run").toFile()
        val previousHome = System.getProperty("user.home")
        System.setProperty("user.home", home.absolutePath)
        try {
            runComposeUiTest(testTimeout = 4.minutes) { block() }
        } finally {
            System.setProperty("user.home", previousHome)
            home.deleteRecursively()
        }
    }
}
