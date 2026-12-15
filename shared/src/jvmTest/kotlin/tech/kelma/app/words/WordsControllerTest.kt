package tech.kelma.app.words

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import tech.kelma.app.CardStudyState
import tech.kelma.app.LocalCardSchedule
import tech.kelma.app.ReviewPhase
import tech.kelma.app.SyncCard
import tech.kelma.app.SyncNote
import tech.kelma.app.SyncedCollection
import tech.kelma.db.KelmaDatabase
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Words view's controller over a real store and a lexicon "downloaded" once, then read from the cache. */
class WordsControllerTest {
    private val netJson = """{"language":"de","rules":{},"tags":["","plural"],"lemmas":[["Haus","noun",100,[["Häuser",[1]]],"w"],["gehen","verb",50,[],"w"],["Katze","noun",10,[],"w"]]}"""

    private fun gzip(text: String): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    private class Setup(val store: WordStore, val controller: WordsController, val downloads: MutableList<String>, val cache: MutableMap<String, ByteArray>)

    private fun TestScope.setup(cache: MutableMap<String, ByteArray> = mutableMapOf(), failDownload: Boolean = false): Setup {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = WordStore(KelmaDatabase(driver))
        val downloads = mutableListOf<String>()
        val lexicon = WordLexicon(cache::get, { name, bytes -> cache[name] = bytes }, { url ->
            downloads += url
            if (failDownload) throw IllegalStateException("offline")
            gzip(netJson)
        })
        val worker = StandardTestDispatcher(testScheduler)
        var time = 1_000L
        return Setup(store, WordsController(store, lexicon, this, { time++ }, {}, worker), downloads, cache)
    }

    private val collection = SyncedCollection(
        notes = mapOf("n1" to SyncNote("n1", fields = listOf("Haus", "<b>house</b>"))),
        cards = mapOf(7L to SyncCard(7, "n1", "Deutsch")),
    )

    @Test
    fun aSyncedLanguageWithoutWordsIsHiddenUnlessAddedHere() = runTest {
        val setup = setup()
        // Arabic's words moved to Darija: Arabic is synced but empty; Darija has them.
        setup.store.applyPulled("ar", WordDataResponse(serverTime = "2026-12-15T00:00:00Z", language = "ar"), snapshot = true)
        setup.store.applyPulled(
            "ary",
            WordDataResponse(serverTime = "2026-12-15T00:00:00Z", language = "ary", marks = listOf(WordMark("ary:دَابَا", "stable", 5))),
            snapshot = true,
        )
        setup.store.applyPulled("es", WordDataResponse(serverTime = "2026-12-15T00:00:00Z", language = "es"), snapshot = true)
        setup.controller.reload()
        advanceUntilIdle()
        assertEquals(listOf("ary"), setup.controller.state.value.languages.map { it.code }, "the empty ones aside")
        assertEquals("Darija", setup.controller.state.value.languages.single().name)

        setup.controller.addLanguage("ar")
        advanceUntilIdle()
        val names = setup.controller.state.value.languages.map { it.name }
        assertEquals(listOf("Darija", "Arabic (MSA)"), names, "added here: shown, empty, under its MSA name")
    }

    @Test
    fun aLanguageAddedHereLoadsItsWordListOnceAndMarksShowAtOnce() = runTest {
        val setup = setup()
        setup.controller.addLanguage("de")
        advanceUntilIdle()
        val state = setup.controller.state.value
        assertEquals(listOf("de"), state.languages.map { it.code })
        assertEquals("Deutsch", state.languages.single().name)
        assertNotNull(state.overview)
        assertEquals(listOf("https://github.com/jdmc43/kelma-lexicon/releases/download/$LexiconVersion/de.json.gz"), setup.downloads)

        setup.controller.mark("de:gehen", WordStage.Stable)
        advanceUntilIdle()
        assertEquals(WordStage.Stable, setup.controller.state.value.overview?.byId?.get("de:gehen")?.stage)
        assertEquals(1, setup.store.pending().size, "waiting for the next sync")

        setup.controller.mark("de:gehen", null)
        advanceUntilIdle()
        assertNull(setup.controller.state.value.overview?.byId?.get("de:gehen"), "the mark cleared: no longer the learner's word")
        setup.controller.reload()
        advanceUntilIdle()
        assertEquals(1, setup.downloads.size, "read from the cache, offline")
    }

    @Test
    fun aLinkedCardsScheduleOnThisDeviceGivesTheState() = runTest {
        val setup = setup()
        setup.controller.addLanguage("de")
        advanceUntilIdle()
        setup.controller.link("de:Haus", "n1")
        advanceUntilIdle()
        assertNull(setup.controller.state.value.overview?.byId?.get("de:Haus"), "linked, but no card of its note read yet")
        val review = LocalCardSchedule(7, ReviewPhase.Review, 0, 1.0, 5.0, 30, 3, 0, 500)
        setup.controller.update(collection, mapOf(7L to review))
        advanceUntilIdle()
        val haus = setup.controller.state.value.overview?.byId?.get("de:Haus")
        assertEquals(WordStage.Stable, haus?.stage, "reviewed here: 30 days")
        val detail = assertNotNull(setup.controller.detail(assertNotNull(haus)))
        assertEquals("Haus → house", detail.notes.single().let { "${it.front} → ${it.back}" })
        setup.controller.update(collection.copy(cards = mapOf(7L to SyncCard(7, "n1", "Deutsch", studyState = CardStudyState.Suspended))), mapOf(7L to review))
        advanceUntilIdle()
        assertNull(setup.controller.state.value.overview?.byId?.get("de:Haus"), "suspended: the card doesn't count")
    }

    @Test
    fun meaningsAndLinkACardsSearchByAnyForm() = runTest {
        val setup = setup()
        setup.controller.addLanguage("de")
        advanceUntilIdle()
        setup.controller.update(collection.copy(notes = collection.notes + ("n2" to SyncNote("n2", fields = listOf("die Häuser", "the houses")))), emptyMap())
        advanceUntilIdle()
        setup.controller.mark("de:Haus", WordStage.InReview)
        setup.controller.setMeaning("de:Haus", "house")
        advanceUntilIdle()
        val row = assertNotNull(setup.controller.state.value.overview?.byId?.get("de:Haus"))
        assertEquals("house", row.meaning)
        val detail = assertNotNull(setup.controller.detail(row))
        val hits = setup.controller.notesFor(detail)
        assertEquals(listOf("n1", "n2"), hits.map { it.guid }, "the word itself first, then a form (Häuser)")
        setup.controller.setMeaning("de:Haus", " ")
        advanceUntilIdle()
        assertEquals("", setup.controller.state.value.overview?.byId?.get("de:Haus")?.meaning)
    }

    @Test
    fun aWordListThatCantBeDownloadedSaysSoAndTriesAgain() = runTest {
        val setup = setup(failDownload = true)
        setup.controller.addLanguage("de")
        advanceUntilIdle()
        val error = setup.controller.state.value.error.orEmpty()
        assertTrue(error.contains("German lemma list couldn't be downloaded"), error)
        assertNull(setup.controller.state.value.overview)
    }
}

class DeckLinkingTest {
    @Test
    fun aDecksCardsAreLinkedToTheWordsTheyTeach() {
        val net = LemmaNet.parse("""{"language":"de","rules":{},"tags":["","plural"],"lemmas":[["Haus","noun",100,[["Häuser",[1]]],"w"],["gehen","verb",50,[],"w"],["Katze","noun",10,[],"w"]]}""")
        val collection = SyncedCollection(
            notes = mapOf(
                "n1" to SyncNote("n1", fields = listOf("<b>Häuser</b>", "houses")),
                "n2" to SyncNote("n2", fields = listOf("Ein ganz langer Satz ohne Wort", "a sentence")),
                "n3" to SyncNote("n3", fields = listOf("gehen", "to go")),
                "n4" to SyncNote("n4", fields = listOf("Katze", "cat")),
                "n5" to SyncNote("n5", fields = listOf("Haus", "house")),
            ),
            cards = mapOf(
                1L to SyncCard(1, "n1", "Deutsch"), 2L to SyncCard(2, "n2", "Deutsch::Sätze"), 3L to SyncCard(3, "n3", "Deutsch"),
                4L to SyncCard(4, "n4", "Deutsch"), 5L to SyncCard(5, "n5", "Spanisch"),
            ),
        )
        val data = WordData(links = listOf(WordLink("de:gehen", "n3", "linker", 1)), marks = listOf(WordMark("de:Katze", "ignored", 1)))
        var id = 0
        val (operations, report) = deckLinkOperations(collection, "Deutsch", "de", net, data, 9) { "id-${++id}" }
        assertEquals(listOf("de:Haus" to "n1"), operations.map { it.lemma to it.note }, "a form finds its lemma; the subdeck's sentence isn't placed")
        assertEquals("auto", operations.single().how)
        assertEquals(DeckLinkReport(linked = 1, alreadyLinked = 1, notPlaced = 2), report, "gehen already linked; the sentence and the ignored Katze left")
        assertEquals(2, deckLinkOperations(collection, null, "de", net, data, 9) { "x" }.second.linked, "every deck: Haus in Spanisch too")
    }
}
