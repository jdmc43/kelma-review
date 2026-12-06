package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.runBlocking
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StarterDeckTest {
    @Test
    fun theStarterDeckShowsEachKindOfCardOnceWithItsPictureAndSpeech() = runBlocking {
        withStore { store ->
            val image = StarterDeck.image()
            assertTrue(image.size in 10_000..100_000, "a small bundled picture (${image.size} bytes)")
            assertFalse(StarterDeck.isIn(store.loadDisplayedCollection()))

            store.addStarterDeck(image, nowMillis = 1_000)
            val collection = store.loadDisplayedCollection()
            assertTrue(StarterDeck.isIn(collection))
            val notes = collection.notes.values.filter { StarterDeck.Tag in it.tags }
            val cards = collection.cards.values.filter { it.deckName == StarterDeck.DeckName }
            assertEquals(StarterDeck.notes.size, notes.size)
            assertEquals(11, cards.size, "ten notes, one of them reversed: about ten cards for the guided review")

            val kinds = notes.map { collection.notetypes.getValue(it.notetypeId).name }.toSet()
            assertEquals(
                setOf("Basic", "Basic (and reversed card)", "Cloze", "Basic (type in the answer)"),
                kinds,
                "Anki's standard note types, so the notes behave the same in Anki and on the web",
            )
            assertTrue(store.loadLocalContent().media.containsKey(StarterDeck.ImageFilename), "the picture is attached")

            val rendered = cards.mapNotNull { collection.reviewCard(it.cardId) }
            assertEquals(cards.size, rendered.size)
            assertTrue(rendered.any { it.typeAnswer != null }, "a typed answer")
            assertTrue(rendered.any { card -> card.frontAudio.any { it.filename.startsWith("kelma-tts:es_ES") } }, "speech")
            assertTrue(rendered.any { StarterDeck.ImageFilename in (it.frontHtml ?: it.front) }, "a picture")
            assertTrue(rendered.any { CardMath.contains(it.backHtml ?: it.back) }, "maths")
            assertTrue(rendered.any { "cloze" in (it.frontHtml ?: "") }, "a cloze")
            assertTrue(rendered.count { "gracias" in it.front || "thank you" in it.front } == 2, "a reversed pair")
        }
    }

    @Test
    fun itReusesTheCollectionsNoteTypesAndIsOfferedOnce() = runBlocking {
        withStore { store ->
            val cloze = NotetypePreset.Cloze.create("Cloze", store.loadDisplayedCollection().notetypes.keys, 500)
            store.contentEditor.saveNotetype(cloze, 500)
            store.addStarterDeck(StarterDeck.image(), nowMillis = 1_000)
            val collection = store.loadDisplayedCollection()
            val clozeNote = collection.notes.values.single { StarterDeck.Tag in it.tags && "{{c1::" in it.fields.first() }
            assertEquals(cloze.notetypeId, clozeNote.notetypeId, "an existing Cloze note type is used, not a copy")
            assertEquals(1, collection.notetypes.values.count { it.name == "Cloze" })
            assertNotNull(collection.notetypes.values.singleOrNull { it.name == "Basic (type in the answer)" })
        }
    }

    private suspend fun withStore(block: suspend (PersistentCollectionStore) -> Unit) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        try {
            block(PersistentCollectionStore(KelmaDatabase(driver)))
        } finally {
            driver.close()
        }
    }
}
