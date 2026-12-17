package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import tech.kelma.app.words.Confusable
import tech.kelma.app.words.FormsTable
import tech.kelma.app.words.HardCardLemma
import tech.kelma.app.words.HardCardWords
import tech.kelma.app.words.LemmaRomanizations
import tech.kelma.app.words.WordStage
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A run's third Again (policy v6) opens the hard-card panel: study, recall once from memory, a hint, Got it. */
@OptIn(ExperimentalTestApi::class)
class HardCardPanelUiTest {
    private val words = HardCardWords(
        lemmas = listOf(
            HardCardLemma(
                "de:bekommen", "de", "bekommen", "verb", FormsTable(emptyList(), emptyList()),
                LemmaRomanizations(null, emptyMap()),
                listOf(
                    Confusable("de:kommen", "kommen", "to come", WordStage.Memorizing, true, false),
                ),
            ),
        ),
        example = "Ich bekam gestern einen Brief.",
    )

    private fun schedule(againsInRun: Int) = LocalCardSchedule(
        cardId = 1, phase = ReviewPhase.Learning, dueAtMillis = Long.MAX_VALUE / 2, stability = 0.2, difficulty = 7.0,
        scheduledDays = 0, repetitions = 3, lapses = 0, lastReviewAtMillis = 1_800_000_000_000L,
        againsInRun = againsInRun,
    )

    private fun reviewer(againsInRun: Int, saved: AtomicReference<BrowseNoteEdit?>) =
        @androidx.compose.runtime.Composable {
            KelmaTheme {
                ReviewScreen(
                    deck = DeckSummary(
                        "Deck", "Deck", listOf(ReviewCard(1, "bekommen", "to get", noteGuid = "n1")), 1, 0, 0,
                    ),
                    syncing = false,
                    canUndo = false,
                    desktopLayout = true,
                    onSync = {},
                    noteEditTarget = { id ->
                        BrowseEditTarget(
                            BrowseCardRow(
                                id, "n1", "bekommen", "to get", "Deck", "Basic", listOf("verb"),
                                BrowseCardState.entries.first(), null, isLocal = true,
                            ),
                            listOf("Front", "Back"),
                            listOf("bekommen", "to get"),
                        )
                    },
                    onSaveNoteEdit = { edit -> saved.set(edit); null },
                    hardCardWordsSource = HardCardWordsSource { guid -> words.takeIf { guid == "n1" } },
                    onCardReviewed = { _, _, _ -> schedule(againsInRun) },
                    onUndo = { null },
                    onBack = {},
                )
            }
        }

    @Test
    fun theThirdAgainStudiesRecallsAndKeepsAHint() = runComposeUiTest {
        val saved = AtomicReference<BrowseNoteEdit?>(null)
        setContent(reviewer(3, saved))
        onNodeWithText("Show Answer").performClick()
        onNodeWithText("Forgot").performClick()

        onNodeWithTag("hard-card-panel").assertExists()
        onNodeWithTag("hard-card-answer").assertExists()
        waitUntil(timeoutMillis = 5_000) {
            runCatching { onNodeWithTag("hard-card-confusable-de:kommen").assertExists() }.isSuccess
        }
        onNodeWithText("to come").assertExists()
        onNodeWithTag("hard-card-example").assertExists()
        onNodeWithTag("hard-card-suspend").assertDoesNotExist()
        onNodeWithTag("hard-card-ready").performClick()

        onNodeWithTag("hard-card-answer").assertDoesNotExist() // from memory
        onNodeWithTag("hard-card-recall").performTextInput("to come")
        onNodeWithTag("hard-card-check").performClick()
        onNodeWithTag("hard-card-wrong").assertExists()
        onNodeWithTag("hard-card-answer").assertExists() // a miss shows it again
        onNodeWithTag("hard-card-recall").performTextReplacement("Get!")
        onNodeWithTag("hard-card-check").performClick()
        onNodeWithTag("hard-card-right").assertExists()
        onNodeWithTag("hard-card-next").performClick()

        onNodeWithTag("hard-card-hint").performTextInput("be-COME → get")
        onNodeWithTag("hard-card-got-it").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.get() != null }
        val edit = checkNotNull(saved.get())
        assertEquals("n1", edit.noteGuid)
        assertEquals(listOf("verb"), edit.tags)
        assertEquals(listOf("bekommen", "to get<div class=\"kelma-hint\">Hint: be-COME → get</div>"), edit.fields)
        waitForIdle()
        onNodeWithTag("hard-card-panel").assertDoesNotExist()
    }

    @Test
    fun theSecondAgainShowsNothing() = noPanelAt(2)

    @Test
    fun theFourthAgainShowsNothing() = noPanelAt(4)

    private fun noPanelAt(againsInRun: Int) = runComposeUiTest {
        setContent(reviewer(againsInRun, AtomicReference(null)))
        onNodeWithText("Show Answer").performClick()
        onNodeWithText("Forgot").performClick()
        waitForIdle()
        onNodeWithTag("hard-card-panel").assertDoesNotExist()
    }

    @Test
    fun aHintGoesInTheHintFieldWhenTheNoteTypeHasOne() {
        assertEquals(
            listOf("w", "m", "a &lt;b&gt;"),
            fieldsWithMemoryHint(listOf("Word", "Meaning", "Mnemonic"), listOf("w", "m", "old"), "a <b>"),
        )
        assertEquals(
            listOf("Text {{c1::x}}", "<div class=\"kelma-hint\">Hint: h</div>"),
            fieldsWithMemoryHint(listOf("Text", "Back Extra"), listOf("Text {{c1::x}}", ""), "h"),
        )
        assertTrue(recallMatches("  Bekommen ", "to get, to receive", listOf("bekommen")))
        assertTrue(recallMatches("receive", "to get, to receive"))
    }
}
