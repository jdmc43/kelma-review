package tech.kelma.app

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import java.nio.file.Files
import kotlin.test.Test

/**
 * The whole app on a new install (its own empty home directory): "How do you want to start?", "I'm new to
 * flashcards", the starter deck in the reviewer with every step of the guided review, then the deck list's next
 * step and tips, basic and advanced Options, Browse and Help. Set KELMA_ONBOARDING_SCREENS to a directory to save
 * a screenshot of each state.
 */
@OptIn(ExperimentalTestApi::class)
class FirstRunAppUiTest {
    @Test
    fun aNewLearnerGoesFromTheFirstQuestionThroughAGuidedFirstReview() = withNewInstall {
        setContent { App(externalPluginsEnabled = false) }
        await(hasTestTag("first-run"), timeoutMillis = 20_000)
        saveScreen("desktop-01-first-run")
        onNodeWithTag("first-run-anki").performClick()
        await(hasText("Bring your Anki decks"))
        saveScreen("desktop-02-first-run-anki")
        onNodeWithTag("first-run-back").performClick()
        onNodeWithTag("first-run-new").performClick()

        await(hasTestTag("guided-review-reveal"), timeoutMillis = 20_000)
        saveScreen("desktop-03-guided-reveal")
        await(hasText("Show Answer"))
        onNodeWithText("Show Answer", useUnmergedTree = true).performClick()
        await(hasTestTag("guided-review-rate"))
        saveScreen("desktop-04-guided-rate")
        onNodeWithText("Good").performClick()
        await(hasTestTag("guided-review-due"))
        saveScreen("desktop-05-guided-due")
        onNodeWithTag("guided-review-next").performClick()
        await(hasTestTag("guided-review-undo"))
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
        await(hasTestTag("deck-list-studied-today"))
        await(hasTestTag("tip-deck-gear"))
        saveScreen("desktop-09-deck-list-next-step")

        onNodeWithText("Options").performClick()
        await(hasTestTag("options-show-advanced"))
        saveScreen("desktop-10-options-basic")
        onNodeWithTag("options-show-advanced").performClick()
        await(hasText("Learning steps"))
        saveScreen("desktop-11-options-advanced")
        onNodeWithTag("tip-fsrs-switch").performScrollTo()
        saveScreen("desktop-12-tip-fsrs-switch")

        onNodeWithText("Browse").performClick()
        await(hasTestTag("tip-browse-search"))
        saveScreen("desktop-13-tip-browse-search")

        onNodeWithText("Decks").performClick()
        await(hasTestTag("deck-list-help"))
        onNodeWithTag("deck-list-help").performClick()
        await(hasTestTag("help-dialog"))
        saveScreen("desktop-14-help")
        onNodeWithTag("help-assistant").performClick()
        await(hasTestTag("tip-assistant"))
        saveScreen("desktop-15-tip-assistant")
    }

    // Generous: the whole suite runs in parallel, and saving an answer shows "Working…" until SQLite commits.
    private fun ComposeUiTest.await(matcher: SemanticsMatcher, timeoutMillis: Long = 20_000) =
        waitUntil(timeoutMillis = timeoutMillis) { onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    /** Reveals the card on screen and answers Good, waiting for each control (saving shows "Working…" between). */
    private fun ComposeUiTest.answerGood() {
        await(hasText("Show Answer"))
        onNodeWithText("Show Answer", useUnmergedTree = true).performClick()
        await(hasText("Good"))
        onNodeWithText("Good").performClick()
        waitForIdle()
    }

    private fun withNewInstall(block: suspend ComposeUiTest.() -> Unit) {
        val home = Files.createTempDirectory("kelma-first-run").toFile()
        val previousHome = System.getProperty("user.home")
        System.setProperty("user.home", home.absolutePath)
        try {
            runComposeUiTest { block() }
        } finally {
            System.setProperty("user.home", previousHome)
            home.deleteRecursively()
        }
    }
}
