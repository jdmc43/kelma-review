package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import tech.kelma.app.PluginCapability.Commands
import tech.kelma.app.PluginCapability.NotesRead
import tech.kelma.app.PluginCapability.NotesWrite
import tech.kelma.app.PluginCapability.Screens
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.db.KelmaDatabase
import tech.kelma.plugin.KelmaDeck
import tech.kelma.plugin.KelmaNewNote
import tech.kelma.plugin.KelmaNewNoteType
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind
import tech.kelma.plugin.KelmaTemplate
import tech.kelma.plugin.KelmaWordOperation
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The collection API plugins get (PR A): read as Browse shows, change through the app's own paths. */
class PluginCollectionApiTest {
    private val fixture = AssistantFixture()
    private val everything = setOf(NotesRead, NotesWrite, Screens)
    private val collection = PluginCollectionBridge(fixture.collection, everything)

    private fun assertKind(kind: Kind, call: () -> Unit) =
        assertEquals(kind, assertFailsWith<KelmaPluginException> { call() }.kind)

    @Test
    fun itReadsTheCollectionAsBrowseShowsIt() {
        assertEquals(listOf("note-hund"), collection.searchNotes("deck:German"))
        assertEquals(listOf(11L, 12L), collection.searchCards("deck:German").sorted())
        val note = collection.notes(listOf("note-hund", "no-such-note")).single()
        assertEquals(listOf("Word", "Meaning", "Article"), note.fields.keys.toList())
        assertEquals(listOf("Hund", "dog", "der"), note.fields.values.toList())
        assertEquals(listOf(11L, 12L), note.cardIds)
        val cards = collection.cards(listOf(12L, 11L, 404L))
        assertEquals(listOf(12L, 11L), cards.map { it.id }, "in the order asked, without what doesn't exist")
        assertEquals(listOf("German", "German"), cards.map { it.deck })
        assertEquals(listOf(1, 0), cards.map { it.template })
        assertEquals(listOf("new", "new"), cards.map { it.phase })
        assertEquals(listOf(KelmaDeck("German")), collection.decks())
        val vocab = collection.noteTypes().single { it.id == VocabTypeId }
        assertEquals(listOf("Word", "Meaning", "Article"), vocab.fields)
        assertEquals(listOf("Recognise", "Article"), vocab.templates.map { it.name })
        assertTrue(collection.noteTypes().single { it.id == ClozeTypeId }.cloze)
    }

    @Test
    fun itsChangesGoThroughTheAppsOwnPathsAndRefreshTheScreens() {
        val added = collection.addNotes(
            listOf(
                KelmaNewNote("Spanish", VocabTypeId, mapOf("Word" to "perro", "Meaning" to "dog"), listOf("animals")),
            ),
        ).single()
        assertTrue(added.cardIds.isNotEmpty())
        assertTrue(added.guid in collection.searchNotes("deck:Spanish"), "Browse finds it")
        assertTrue(KelmaDeck("Spanish") in collection.decks(), "its deck was made")
        assertTrue(fixture.changes > 0, "the screens were told")

        assertEquals(AssistantFixture.Now, collection.notes(listOf(added.guid)).single().modifiedAtMillis, "made now")
        assertTrue(collection.cards(added.cardIds).all { it.modifiedAtMillis > 0 }, "a new card has a time too")
        collection.updateNote(added.guid, mapOf("Meaning" to "the dog"), tags = null)
        var note = collection.notes(listOf(added.guid)).single()
        assertEquals(listOf("perro", "the dog", ""), note.fields.values.toList(), "only the field named changes")
        assertEquals(listOf("animals"), note.tags)

        collection.addTags(listOf(added.guid), listOf("Animals", "pets"))
        collection.removeTags(listOf(added.guid), listOf("ANIMALS"))
        note = collection.notes(listOf(added.guid)).single()
        assertEquals(listOf("pets"), note.tags, "tags compare without case, as in Browse")

        val card = added.cardIds.first()
        collection.moveCards(listOf(card), "Spanish::Nouns")
        collection.setSuspended(listOf(card), true)
        val moved = collection.cards(listOf(card)).single()
        assertEquals("Spanish::Nouns", moved.deck)
        assertTrue(moved.suspended)

        collection.createDeck("French::Verbs")
        assertTrue(listOf(KelmaDeck("French"), KelmaDeck("French::Verbs")).all { it in collection.decks() })

        collection.deleteNotes(listOf(added.guid, "no-such-note"))
        assertEquals(emptyList(), collection.notes(listOf(added.guid)))
    }

    @Test
    fun aDownloadedNoteChangedHereShowsWhenItChanged() {
        assertEquals(0L, collection.notes(listOf("note-hund")).single().modifiedAtMillis, "the fixture gives none")
        collection.updateNote("note-hund", mapOf("Meaning" to "hound"), tags = null)
        assertEquals(AssistantFixture.Now, collection.notes(listOf("note-hund")).single().modifiedAtMillis)
    }

    @Test
    fun noteTypesAndMediaAreMadeAsTheAppMakesThem() {
        val made = collection.createNoteType(
            KelmaNewNoteType(
                "Sentence",
                listOf("Sentence", "Translation"),
                listOf(KelmaTemplate("Card 1", "{{Sentence}}", "{{FrontSide}}<hr id=answer>{{Translation}}")),
                ".card { font-size: 20px; }",
            ),
        )
        assertEquals(listOf("Sentence", "Translation"), made.fields)
        assertTrue(".card { font-size: 20px; }" in made.css)
        assertEquals(made, collection.noteTypes().single { it.name == "Sentence" })
        collection.addNotes(listOf(KelmaNewNote("German", made.id, mapOf("Sentence" to "Der Hund schläft."))))

        val sound = byteArrayOf(1, 2, 3)
        assertEquals("schlaeft.mp3", collection.storeMedia("schlaeft.mp3", sound))
        assertContentEquals(sound, collection.readMedia("schlaeft.mp3"))
        assertTrue("schlaeft.mp3" in collection.mediaNames())
        val another = collection.storeMedia("schlaeft.mp3", byteArrayOf(9))
        assertNotEquals("schlaeft.mp3", another, "another file gets its own name")
        assertNull(collection.readMedia("nothing.png"))
    }

    @Test
    fun itRefusesWhatTheAppRefusesInWordsForTheLearner() {
        assertKind(Kind.NotFound) { collection.addNotes(listOf(KelmaNewNote("German", 404L, mapOf("Front" to "x")))) }
        assertKind(Kind.Invalid) {
            collection.addNotes(listOf(KelmaNewNote("German", VocabTypeId, mapOf("Front" to "x"))))
        }
        assertKind(Kind.Invalid) { collection.addNotes(listOf(KelmaNewNote(" ", VocabTypeId, mapOf("Word" to "x")))) }
        assertKind(Kind.NotFound) { collection.updateNote("no-such-note", mapOf("Word" to "x"), null) }
        assertKind(Kind.Invalid) { collection.updateNote("note-hund", mapOf("Nope" to "x"), null) }
        assertKind(Kind.Invalid) {
            collection.createNoteType(KelmaNewNoteType("vocab", listOf("A"), listOf(card("{{A}}"))))
        }
        assertKind(Kind.Invalid) {
            collection.createNoteType(KelmaNewNoteType("Broken", listOf("A"), listOf(card("{{B}}"))))
        }
    }

    @Test
    fun theLearnersWordsAsWordsKeepsThem() {
        val results = collection.wordOperations(
            listOf(
                KelmaWordOperation("00000000-0000-4000-8000-000000000001", "link", "de", "de:Hund", noteGuid = "note-hund", how = "linker", atMillis = 5),
                KelmaWordOperation("00000000-0000-4000-8000-000000000002", "mark", "de", "de:Katze", state = "stable", atMillis = 6),
                KelmaWordOperation("00000000-0000-4000-8000-000000000003", "link", "de", "de:Haus", noteGuid = "note-hund", how = "card", atMillis = 7),
            ),
        )
        assertEquals(listOf(true, true, false), results.map { it.recorded })
        assertEquals("link needs a note, how and at", results.last().error, "KelmaSync's rules: how must be one it knows")
        val words = collection.words("de")
        assertEquals(listOf("de:Hund" to "note-hund"), words.links.map { it.lemma to it.noteGuid })
        assertEquals(listOf("de:Katze" to "stable"), words.marks.map { it.lemma to it.state })
        assertEquals(listOf(11L, 12L), words.cards.map { it.cardId }.sorted(), "the linked note's cards, as this device schedules them")
        assertTrue(words.cards.all { it.phase == "new" && it.noteGuid == "note-hund" })
        assertEquals(listOf("de"), collection.wordLanguages())
        assertKind(Kind.NotAllowed) { PluginCollectionBridge(fixture.collection, setOf(NotesRead)).wordOperations(emptyList()) }
        assertEquals(0, PluginCollectionBridge(fixture.collection, setOf(NotesRead)).words("de").marks.size - 1)
    }

    @Test
    fun eachPartNeedsItsCapability() {
        val readOnly = PluginCollectionBridge(fixture.collection, setOf(NotesRead))
        assertEquals(listOf(KelmaDeck("German")), readOnly.decks())
        assertKind(Kind.NotAllowed) { readOnly.createDeck("Spanish") }
        assertKind(Kind.NotAllowed) { PluginCollectionBridge(fixture.collection, setOf(Commands)).decks() }
        assertKind(Kind.NotAllowed) { PluginScreensBridge(PluginUi(), null, setOf(NotesRead)).browse("deck:German") }
        assertKind(Kind.Unavailable) { PluginCollectionBridge(null, everything).decks() }
    }

    @Test
    fun screensOpenAsTheAppsOwnButtonsDo() = runBlocking {
        val ui = PluginUi()
        val screens = PluginScreensBridge(ui, null, setOf(Screens))
        val opened = async(start = CoroutineStart.UNDISPATCHED) { ui.places.take(2).toList() }
        screens.browse("deck:German")
        screens.add(KelmaNewNote("German", VocabTypeId, mapOf("Word" to "Katze"), listOf("animals")))
        assertEquals(
            listOf(
                AppPlace.Browse("deck:German"),
                AppPlace.Add("German", VocabTypeId, mapOf("Word" to "Katze"), listOf("animals")),
            ),
            opened.await(),
        )
    }

    @Test
    fun aQuestionWaitsForTheLearnersChoice() = runBlocking {
        val ui = PluginUi()
        val services = PluginRuntimeServices("KelmaConnect", null, ui, settingsFor("tech.kelma.connect"))
        val choice = async(Dispatchers.Default) {
            askLearner(services, setOf(Screens), "Allow asbplayer?", "It wants to add cards.", listOf("Allow", "Deny"))
        }
        val question = ui.questions.first { it.isNotEmpty() }.single()
        assertEquals("KelmaConnect", question.pluginName)
        assertEquals(listOf("Allow", "Deny"), question.choices)
        ui.answer(question, "Allow")
        assertEquals("Allow", choice.await())
        assertTrue(ui.questions.value.isEmpty())

        val dismissed = async(Dispatchers.Default) { askLearner(services, setOf(Screens), "Again?", "", listOf("Yes")) }
        ui.answer(ui.questions.first { it.isNotEmpty() }.single(), null)
        assertNull(dismissed.await())
        assertKind(Kind.Invalid) { askLearner(services, setOf(Screens), "Too many", "", List(5) { "Choice $it" }) }
        assertKind(Kind.NotAllowed) { askLearner(services, setOf(NotesRead), "Allow?", "", listOf("Yes")) }
    }

    @Test
    fun aPluginKeepsItsSettingsUntilItIsUninstalled() {
        val persistence = pluginPersistence()
        persistence.install(PluginManifest("tech.kelma.connect", "KelmaConnect", "0.2.0", 1, "x.Y"), 1L)
        val settings = PluginSettingsBridge(PluginSettingsStore(persistence, "tech.kelma.connect", Json))
        settings.put("config", mapOf("port" to 8765, "origins" to listOf("http://localhost"), "key" to null))
        settings.put("allowed", true)
        assertEquals(
            mapOf("port" to 8765L, "origins" to listOf("http://localhost"), "key" to null),
            settings.get("config"),
        )
        assertEquals(setOf("allowed", "config"), settings.keys())
        settings.remove("allowed")
        assertNull(settings.get("allowed"))
        persistence.uninstall("tech.kelma.connect")
        assertEquals(emptyList(), persistence.settingKeys("tech.kelma.connect"), "uninstalling deletes them")
    }

    private fun card(front: String) = KelmaTemplate("Card 1", front, "{{A}}")

    private fun pluginPersistence(): PluginPersistence {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        return PluginPersistence(KelmaDatabase(driver), Json)
    }

    private fun settingsFor(pluginId: String) = PluginSettingsStore(pluginPersistence(), pluginId, Json)
}
