package tech.kelma.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import tech.kelma.plugin.KelmaNewNote
import tech.kelma.plugin.KelmaReviewerState
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The reviewer, Browse and the Add screen carry out what plugins ask, with their own controls (part B3). */
@OptIn(ExperimentalTestApi::class)
class PluginScreensUiTest {
    private val ui = PluginUi()
    private val screens = PluginScreensBridge(ui, null, setOf(PluginCapability.Screens))

    /** A call from the plugin's own thread, while the screens keep running. */
    private fun ComposeUiTest.fromPlugin(call: () -> Boolean): Boolean {
        val result = CompletableFuture<Boolean>()
        thread { result.complete(call()) }
        waitUntil(timeoutMillis = 5_000) { result.isDone }
        return result.get()
    }

    @Test
    fun thePluginTurnsTheCardAndAnswersItAsTheButtonsDo() = runComposeUiTest {
        val answered = AtomicReference<Pair<Long, Rating>?>(null)
        var reviewing by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalPluginUi provides ui) {
                KelmaTheme {
                    if (reviewing) {
                        val cards = listOf(ReviewCard(1L, "front 1", "back 1"), ReviewCard(2L, "front 2", "back 2"))
                        ReviewScreen(
                            deck = DeckSummary("French", "French", cards, cards.size, 0, 0),
                            syncing = false,
                            canUndo = false,
                            options = DeckOptions(autoplayAudio = false),
                            onSync = {},
                            onCardReviewed = { cardId, rating, _ ->
                                answered.set(cardId to rating)
                                testSchedule(cardId)
                            },
                            onUndo = { null },
                            onBack = {},
                            desktopLayout = false,
                        )
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { screens.reviewer()?.cardId == 1L }
        assertTrue(fromPlugin { screens.showAnswer() })
        assertEquals(true, screens.reviewer()?.answerShown, "shown by the time the call returns")
        assertTrue(fromPlugin { screens.showQuestion() })
        assertEquals(false, screens.reviewer()?.answerShown)
        fromPlugin { screens.showAnswer() }
        assertTrue(fromPlugin { screens.answer(4) })
        assertEquals(KelmaReviewerState("French", 2L, answerShown = false, canUndo = false), screens.reviewer())
        assertEquals(1L to Rating.Easy, answered.get())
        reviewing = false
        waitUntil(timeoutMillis = 5_000) { screens.reviewer() == null }
    }

    @Test
    fun browseSelectsTheCardAPluginAsksFor() = runComposeUiTest {
        val collection = SyncedCollection(
            notes = mapOf(
                "n1" to SyncNote("n1", NotetypeCatalog.BasicId, listOf("bonjour", "hello"), emptyList()),
                "n2" to SyncNote("n2", NotetypeCatalog.BasicId, listOf("hola", "hello"), emptyList()),
            ),
            cards = mapOf(1L to SyncCard(1L, "n1", "French"), 2L to SyncCard(2L, "n2", "Spanish")),
            notetypes = NotetypeCatalog.definitions,
            deckNames = setOf("French", "Spanish"),
        )
        ui.shown.value = PluginShown(screen = "browse")
        setContent {
            CompositionLocalProvider(LocalPluginUi provides ui) {
                KelmaTheme {
                    BrowseScreen(
                        collection = collection,
                        schedules = emptyMap(),
                        nowMillis = 1_704_067_200_000L,
                        syncing = false,
                        onBack = {},
                        onDecks = {},
                        onSync = {},
                        onAdd = {},
                        onStudyDeck = {},
                        onSaveEdit = { null },
                        onDeleteNote = {},
                    )
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { ui.shown.value.browseSelection.isEmpty() }
        assertTrue(screens.selectInBrowse(2L))
        waitUntil(timeoutMillis = 5_000) { screens.browseSelection() == 2L }
        onNodeWithTag("browse-row-1", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { screens.browseSelection() == 1L }

        assertTrue(screens.selectInBrowse(listOf(2L, 1L)))
        waitUntil(timeoutMillis = 5_000) { screens.browseSelectedCards() == listOf(2L, 1L) }
        onNodeWithText("2 cards selected · showing this one").assertIsDisplayed()
        assertTrue(screens.sortBrowse("deck", ascending = false))
        waitUntil(timeoutMillis = 5_000) { ui.browseSortRequest.value == null }
        onNodeWithTag("browse-list").onChildren()[0].assert(hasTestTag("browse-row-2"))
    }

    @Test
    fun theAddScreenTakesAPluginsFieldsAndKeepsTheRest() = runComposeUiTest {
        val saved = AtomicReference<NewNoteDraft?>(null)
        var prefill by mutableStateOf<AddPrefill?>(
            AddPrefill("Travel", NotetypeCatalog.BasicId, mapOf("Front" to "bon", "Back" to "good"), listOf("a")),
        )
        setContent {
            CompositionLocalProvider(LocalPluginUi provides ui) {
                KelmaTheme {
                    AddScreen(
                        deckNames = listOf("French", "Travel"),
                        prefill = prefill,
                        onPrefilled = { prefill = null },
                        onBack = {},
                        onSave = { draft ->
                            saved.set(draft)
                            Result.success(1)
                        },
                    )
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { prefill == null }
        waitUntil(timeoutMillis = 5_000) { screens.addDraft()?.fields?.get("Front") == "bon" }
        val fields = mapOf("Front" to "bon", "Back" to "good")
        val shown = KelmaNewNote("Travel", NotetypeCatalog.BasicId, fields, listOf("a"))
        assertEquals(shown, screens.addDraft())
        val more = KelmaNewNote("Travel", NotetypeCatalog.BasicId, mapOf("Front" to "jour"), listOf("b"))
        prefill = AddPrefill(more.deck, more.noteTypeId, more.fields, more.tags, newNote = false, append = true)
        waitUntil(timeoutMillis = 5_000) { prefill == null }
        onNodeWithTag("add-save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.get() != null }
        assertEquals(
            NewNoteDraft(NotetypeCatalog.BasicId, "Travel", listOf("bonjour", "good"), listOf("a", "b")),
            saved.get(),
            "Front appended to, Back kept, tags joined",
        )
    }
}
