package tech.kelma.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

@OptIn(ExperimentalTestApi::class)
class TypeAnswerReviewUiTest {
    @Test
    fun theBoxTakesTheKeyboardEnterRevealsAndTypingNeverRates() = runComposeUiTest {
        val rated = AtomicReference<Rating?>(null)
        val optionsOpened = AtomicBoolean(false)
        val card = typeCard()
        setContent {
            KelmaTheme {
                ReviewScreen(
                    deck = DeckSummary("German", "German", listOf(card), 0, 0, 1),
                    syncing = false,
                    canUndo = false,
                    onSync = {},
                    onOptions = { optionsOpened.set(true) },
                    onCardReviewed = { cardId, rating, _ ->
                        rated.set(rating)
                        LocalCardSchedule(cardId, ReviewPhase.Review, Long.MAX_VALUE, 1.0, 5.0, 1, 1, 0, 0L)
                    },
                    onUndo = { null },
                    onBack = {},
                    desktopLayout = true,
                )
            }
        }
        waitForIdle()
        val box = onNodeWithTag("type-answer-field")
        box.assertIsDisplayed()
        waitUntil(timeoutMillis = 5_000) { runCatching { box.assertIsFocused() }.isSuccess }

        // Review shortcuts (Space reveals, O opens Options, 3 rates) are plain typing here.
        box.performKeyInput { press(Key.Spacebar); press(Key.O); press(Key.Three) }
        box.performTextInput("Gutn Morgen")
        waitForIdle()
        onNodeWithText("Show Answer").assertIsDisplayed()
        assertFalse(optionsOpened.get())
        assertEquals(null, rated.get())

        box.performKeyInput { press(Key.Enter) }
        waitForIdle()
        onNodeWithTag("type-answer-field").assertDoesNotExist()
        onNodeWithText("You typed:", substring = true).assertIsDisplayed()
        onNodeWithText("Correct answer: Guten Morgen", substring = true).assertIsDisplayed()

        // The answer side is the reviewer's again: 3 rates Good.
        onRoot().performKeyInput { press(Key.Three) }
        waitUntil(timeoutMillis = 5_000) { rated.get() != null }
        assertEquals(Rating.Good, rated.get())
    }

    @Test
    fun theAnswerDocumentComparesWhatWasTyped() {
        val card = typeCard()
        val prompt = requireNotNull(card.typeAnswer)
        val answer = TypeAnswerTemplate.answerWithComparison(card.fullAnswerHtml.orEmpty(), prompt, "Guten Morgen")
        val document = buildCardHtmlDocument(CardHtmlFace(answer, "", emptyList()), desktop = true)
        assertTrue("<hr id=answer><code id=typeans>" in document)
        assertTrue("<span class=kelma-sr-only>Correct answer typed: Guten Morgen" in document)
        assertTrue(TypeAnswerComparison.Css in document.substringBefore("</style>"))
    }

    private fun androidx.compose.ui.test.KeyInjectionScope.press(key: Key) {
        keyDown(key)
        keyUp(key)
    }

    private fun typeCard(): ReviewCard {
        val definition = Json.parseToJsonElement(
            """{"flds":[{"name":"Front"},{"name":"Back"}],"tmpls":[{"name":"Card 1",""" +
                """"qfmt":"{{Front}}<br>{{type:Back}}","afmt":"{{FrontSide}}<hr id=answer>{{Back}}"}]}""",
        ) as JsonObject
        return CardTemplateRenderer.render(
            SyncCard(cardId = 5, noteGuid = "n5", deckName = "German"),
            SyncNote(guid = "n5", notetypeId = 1, fields = listOf("Good morning", "Guten Morgen")),
            SyncNotetype(1, "Basic (type in the answer)", definition),
            emptyMap(),
        )
    }
}
