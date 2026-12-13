package tech.kelma.app

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.plugin.KelmaNewNote
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind
import tech.kelma.plugin.KelmaReviewerState
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What plugins ask of Kelma's screens, checked against what the screens say they show (part B3). */
class PluginScreensApiTest {
    private val fixture = AssistantFixture()
    private val ui = PluginUi()
    private val screens = PluginScreensBridge(ui, fixture.collection, setOf(PluginCapability.Screens))

    private fun assertKind(kind: Kind, call: () -> Unit) =
        assertEquals(kind, assertFailsWith<KelmaPluginException> { call() }.kind)

    /** The requests the screens receive while [block] runs. */
    private fun requests(block: () -> Unit): List<PluginRequest> = runBlocking {
        val seen = mutableListOf<PluginRequest>()
        val collecting = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            ui.requests.collect { seen += it }
        }
        block()
        collecting.cancel()
        seen
    }

    @Test
    fun browseAndAddAnswerOnlyWhileTheyShow() {
        assertEquals("decks", screens.current())
        assertFalse(screens.selectInBrowse(11L))
        assertNull(ui.browseSelectRequest.value)
        val note = KelmaNewNote("German", VocabTypeId, mapOf("Word" to "Katze"))
        assertEquals(emptyList(), requests { assertFalse(screens.fillAdd(note, append = true)) })

        ui.shown.value = PluginShown(screen = "browse", browseSelection = listOf(12L, 11L))
        assertEquals(12L, screens.browseSelection())
        assertEquals(listOf(12L, 11L), screens.browseSelectedCards())
        assertTrue(screens.selectInBrowse(11L))
        assertEquals(listOf(11L), ui.browseSelectRequest.value, "kept until Browse selects it")
        assertTrue(screens.selectInBrowse(listOf(12L, 11L)))
        assertEquals(listOf(12L, 11L), ui.browseSelectRequest.value)
        assertTrue(screens.sortBrowse("due", ascending = false))
        assertEquals(BrowseSorting(BrowseSort.Due, ascending = false), ui.browseSortRequest.value)
        assertFalse(screens.sortBrowse("colour", ascending = true))
        assertNull(screens.addDraft())

        val draft = PluginAddDraft("German", VocabTypeId, mapOf("Word" to "Hund"), listOf("a"))
        ui.shown.value = PluginShown(screen = "add", addDraft = draft)
        assertEquals(KelmaNewNote("German", VocabTypeId, mapOf("Word" to "Hund"), listOf("a")), screens.addDraft())
        val filled = requests { assertTrue(screens.fillAdd(note, append = true)) }.single() as PluginRequest.FillAdd
        assertEquals(mapOf("Word" to "Katze"), filled.note.fields)
        assertTrue(filled.note.append)
        assertFalse(filled.note.newNote, "the screen's other fields stay")
    }

    @Test
    fun aNoteOpensInBrowseWithItsFirstCardSelected() = runBlocking {
        val place = async(start = CoroutineStart.UNDISPATCHED) { ui.places.first() }
        screens.editNote("note-hund")
        assertEquals(AppPlace.Browse("cid:11"), place.await())
        assertEquals(listOf(11L), ui.browseSelectRequest.value)
        assertKind(Kind.NotFound) { screens.editNote("no-such-note") }
    }

    @Test
    fun decksOpenByTheirOwnNames() {
        assertEquals(
            listOf(PluginRequest.OpenDeck("German", study = false), PluginRequest.OpenDeck("German", study = true)),
            requests {
                assertTrue(screens.deckOverview("german"))
                assertTrue(screens.study("GERMAN"))
                assertFalse(screens.study("Nowhere"))
            },
        )
        assertEquals(listOf(PluginRequest.OpenDeck(null)), requests { screens.deckList() })
    }

    @Test
    fun theReviewerDoesOnlyWhatItCanNow() {
        assertNull(screens.reviewer())
        assertEquals(
            emptyList(),
            requests { assertFalse(screens.showAnswer()); assertFalse(screens.answer(3)); assertFalse(screens.undo()) },
        )

        ui.shown.value = PluginShown("review", reviewer = PluginReviewerView("German", 11L, false, canUndo = false))
        assertEquals(KelmaReviewerState("German", 11L, answerShown = false, canUndo = false), screens.reviewer())
        assertEquals(
            listOf(PluginRequest.Reviewer.ShowAnswer, PluginRequest.Reviewer.RestartTimer),
            requests {
                assertTrue(screens.showAnswer())
                assertFalse(screens.answer(3), "the answer isn't showing yet")
                assertTrue(screens.restartTimer())
                assertFalse(screens.undo())
            },
        )
        ui.shown.value = PluginShown("review", reviewer = PluginReviewerView("German", 11L, true, canUndo = true))
        assertEquals(
            listOf(PluginRequest.Reviewer.Answer(Rating.Good), PluginRequest.Reviewer.Undo),
            requests { assertTrue(screens.answer(3)); assertTrue(screens.undo()) },
        )
        assertKind(Kind.Invalid) { screens.answer(5) }
        ui.shown.value = PluginShown("review", reviewer = PluginReviewerView("German", null, false, canUndo = false))
        assertFalse(screens.replayAudio(), "no card: the reviewer waits or is done")
    }

    @Test
    fun aFileOpensInTheImportDialogAndQuitAsksTheApp() {
        val file = Files.createTempFile("deck", ".apkg").toFile().apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val seen = requests {
            screens.importFile(file.path)
            screens.quit()
        }
        val import = seen.first() as PluginRequest.Import
        assertEquals(file.name, import.document.filename)
        assertEquals(listOf<Byte>(1, 2, 3), import.document.bytes.toList())
        assertEquals(PluginRequest.Quit, seen.last())
        assertKind(Kind.NotFound) { screens.importFile(file.path + ".gone") }
    }

    @Test
    fun aPluginWithoutTheCapabilityCantUseTheScreens() {
        val refused = PluginScreensBridge(ui, fixture.collection, setOf(PluginCapability.NotesRead))
        assertKind(Kind.NotAllowed) { refused.current() }
        assertKind(Kind.NotAllowed) { refused.quit() }
    }
}
