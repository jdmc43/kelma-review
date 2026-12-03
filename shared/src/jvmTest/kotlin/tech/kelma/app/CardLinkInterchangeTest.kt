package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Card prerequisites travel in Kelma JSON v2 (`cardLinks`) and in the .apkg/.colpkg files Kelma writes. */
class CardLinkInterchangeTest {
    private val now = 1_800_000_000_000L
    private val service = CollectionInterchangeService(JvmTemporarySqliteFiles())
    private val atom = key("atom")
    private val bond = key("bond")
    private val acid = key("acid")
    private val links = setOf(CardLink(atom, bond), CardLink(bond, acid))

    @Test
    fun kelmaJsonCarriesEveryLinkOfTheCollectionAndImportingTwiceAddsThemOnce() {
        val file = export(CollectionExportFormat.KelmaJson, deckName = null)
        val encoded = Json.decodeFromString<KelmaJsonExport>(file.bytes.decodeToString())
        assertEquals(KelmaJsonCardLink(KelmaJsonCardRef("atom", 0), KelmaJsonCardRef("bond", 0)), encoded.cardLinks[1])
        assertEquals(2, encoded.cardLinks.size)
        assertEquals(0, file.leftOutCardLinks)

        val database = emptyDatabase()
        val store = PersistentCollectionStore(database)
        val first = store.importCollection(preview(file), now)
        val again = store.importCollection(preview(file), now)
        assertEquals(2, first.addedCardLinks)
        assertTrue(", 2 prerequisite links" in first.message, first.message)
        assertEquals(0, again.addedCardLinks)
        assertEquals(links, store.loadLocalContent().cardLinks)
        val uploads = CardLinkPersistence(database.kelmaQueries).pendingUploads()
        assertEquals(2, uploads.size, "imported links sync like links made on this device")
    }

    @Test
    fun aDeckExportCarriesOnlyLinksInsideTheDeckAndSaysHowManyItLeftOut() {
        val file = export(CollectionExportFormat.KelmaJson, deckName = "Chemistry")
        val encoded = Json.decodeFromString<KelmaJsonExport>(file.bytes.decodeToString())
        assertEquals(listOf(CardLink(bond, acid)), encoded.cardLinks.fromKelmaJson())
        assertEquals(1, file.leftOutCardLinks)
        assertEquals(
            "Exported Chemistry.kelma.json · 1 prerequisite link to a card outside this deck was left out",
            file.message,
        )
    }

    @Test
    fun packagesKeepLinksInTheirSidecarAndLinksFollowAConflictingNotesCopy() {
        listOf(CollectionExportFormat.AnkiDeckPackage, CollectionExportFormat.AnkiCollectionPackage).forEach { format ->
            val file = export(format, deckName = null)
            val sidecar = AnkiPackageArchive.open(file.bytes).use { it.read(CardLinksPackageEntry).decodeToString() }
            fun ref(guid: String) = "{\"note_guid\":\"$guid\",\"ord\":0}"
            fun link(from: String, to: String) = "{\"prerequisite\":${ref(from)},\"dependent\":${ref(to)}}"
            assertEquals(
                "{\"format\":\"kelma-card-links\",\"version\":1,\"links\":[${link("bond", "acid")},${link("atom", "bond")}]}",
                sidecar,
                "the file KelmaSync's importer reads",
            )
            val store = emptyStore()
            // A different note already holds the GUID "atom": the import keeps its note as a copy.
            store.importCollection(
                CollectionImportPlan(
                    sourceName = "local",
                    decks = setOf("Physics"),
                    notetypes = emptyList(),
                    notes = listOf(ImportedNote(1, "atom", NotetypeCatalog.BasicId, listOf("other", ""), emptyList())),
                    cards = listOf(ImportedCard(1, 1, "Physics", 0)),
                    reviews = emptyList(),
                    media = emptyList(),
                ),
                now,
            )
            val report = store.importCollection(preview(file), now)
            assertEquals(1, report.copiedConflicts, format.name)
            val copied = store.loadLocalContent().cardLinks.single { it.dependent == bond }.prerequisite
            assertTrue(copied.noteGuid.startsWith("atom-import-"), copied.toString())
            assertEquals(2, report.addedCardLinks, format.name)
        }
    }

    @Test
    fun aLinkThatWouldMakeALoopIsSkippedAndADamagedSidecarCostsOnlyTheLinks() {
        val file = export(CollectionExportFormat.KelmaJson, deckName = null)
        val store = emptyStore()
        store.importCollection(preview(file), now)
        store.setCardLinks(setOf(CardLink(atom, bond)), linked = false, nowMillis = now + 1)
        store.setCardLinks(setOf(CardLink(acid, atom)), linked = true, nowMillis = now + 2)
        val report = store.importCollection(preview(file), now)
        assertEquals(0, report.addedCardLinks)
        assertEquals(1, report.skippedCardLinks)
        assertTrue("1 prerequisite links skipped" in report.message, report.message)

        val apkg = export(CollectionExportFormat.AnkiDeckPackage, null)
        val damaged = AnkiPackageArchive.open(apkg.bytes).use { archive ->
            val entries = listOf("meta", "collection.anki21b", "collection.anki2", "media")
                .map { StoredZipEntry(it, archive.read(it)) }
            writeStoredZip(entries + StoredZipEntry(CardLinksPackageEntry, "{oops".encodeToByteArray()))
        }
        val plan = service.previewImport(InterchangeDocument("damaged.apkg", damaged))
        assertEquals(3, plan.notes.size)
        assertTrue(plan.cardLinks.isEmpty())
        assertTrue(plan.warnings.any { "prerequisites could not be read" in it }, plan.warnings.toString())
    }

    private fun export(format: CollectionExportFormat, deckName: String?): CollectionExportFile = service.export(
        collection = collection(),
        options = CollectionExportOptions(format, deckName, includeMedia = false),
        deckOptions = emptyMap(),
        presets = DeckPresetState(),
        schedules = emptyMap(),
        localReviews = emptyList(),
        exportedAtMillis = now,
        cardLinks = links + CardLink(atom, key("deleted")),
    )

    private fun collection(): SyncedCollection {
        val decks = mapOf("atom" to "Physics", "bond" to "Chemistry", "acid" to "Chemistry")
        val notes = decks.keys.associateWith { SyncNote(it, NotetypeCatalog.BasicId, listOf(it, "back")) }
        val cards = decks.entries.mapIndexed { index, (guid, deck) ->
            SyncCard(index + 1L, guid, deck, 0, JsonObject(emptyMap()))
        }
        return SyncedCollection(
            notes = notes,
            cards = cards.associateBy(SyncCard::cardId),
            notetypes = NotetypeCatalog.definitions,
            deckNames = decks.values.toSet(),
        )
    }

    private fun preview(file: CollectionExportFile) =
        service.previewImport(InterchangeDocument(file.filename, file.bytes))

    private fun emptyStore() = PersistentCollectionStore(emptyDatabase())

    private fun emptyDatabase(): KelmaDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        return KelmaDatabase(driver)
    }

    private fun key(guid: String) = CardKey(guid, 0)
}
