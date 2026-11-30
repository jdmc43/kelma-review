package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import tech.kelma.db.KelmaDatabase

/** Importing or attaching media must not read every media file already in the collection. */
class MediaImportScalingTest {
    private val existingCount = 400

    private fun storeWithManyDownloadedFiles(cache: CountingMediaCache): Pair<JdbcSqliteDriver, PersistentCollectionStore> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver), mediaCache = cache)
        val media = (0 until existingCount).associate { index ->
            val name = "existing-$index.jpg"
            name to SyncMediaFile(name, "v1", byteArrayOf(1, 2, index.toByte(), (index shr 8).toByte()))
        }
        store.replaceCollection(SyncedCollection(media = media))
        cache.reads.clear()
        return driver to store
    }

    private fun plan(media: List<ImportedMedia>) = CollectionImportPlan(
        sourceName = "test.apkg",
        decks = emptySet(),
        notetypes = emptyList(),
        notes = emptyList(),
        cards = emptyList(),
        reviews = emptyList(),
        media = media,
    )

    @Test
    fun importReadsOnlyTheExistingFilesWhoseNamesClash() {
        val cache = CountingMediaCache()
        val (driver, store) = storeWithManyDownloadedFiles(cache)
        val sameBytes = byteArrayOf(1, 2, 7, 0)
        val result = store.importCollection(
            plan(
                listOf(
                    ImportedMedia("brand-new.png", byteArrayOf(9, 9, 9)),
                    ImportedMedia("existing-3.jpg", byteArrayOf(5, 5, 5)),
                    ImportedMedia("existing-7.jpg", sameBytes),
                ),
            ),
            1_000L,
        )

        assertEquals(listOf("existing-3.jpg", "existing-7.jpg"), cache.reads.filter { it.startsWith("existing-") }.sorted())
        assertEquals(2, result.addedMedia)
        assertEquals(1, result.renamedMedia)
        val renamed = store.loadLocalContent().media.keys.single { it.startsWith("existing-3-") }
        assertTrue(renamed.matches(Regex("existing-3-[0-9a-f]{8}\\.jpg")), renamed)
        assertContentEquals(byteArrayOf(5, 5, 5), cache.read(renamed))
        assertContentEquals(byteArrayOf(1, 2, 3, 0), cache.read("existing-3.jpg"))
        assertEquals(setOf("brand-new.png", renamed), store.loadLocalContent().media.keys)
        driver.close()
    }

    @Test
    fun attachingAFileReadsNoExistingMediaUnlessTheNameIsTaken() {
        val cache = CountingMediaCache()
        val (driver, store) = storeWithManyDownloadedFiles(cache)

        store.saveMediaAttachment("photo.png", "image/png", byteArrayOf(4, 4), 10L)
        assertEquals(emptyList(), cache.reads.filter { it.startsWith("existing-") })

        val clash = store.saveMediaAttachment("existing-12.jpg", "image/jpeg", byteArrayOf(4, 4, 4), 11L)
        assertEquals(listOf("existing-12.jpg"), cache.reads.filter { it.startsWith("existing-") })
        assertTrue(clash.filename.matches(Regex("existing-12-[0-9a-f]{8}\\.jpg")), clash.filename)
        driver.close()
    }

    @Test
    fun repeatedImportOfTheSamePackageAddsNothing() {
        val cache = CountingMediaCache()
        val (driver, store) = storeWithManyDownloadedFiles(cache)
        val media = listOf(ImportedMedia("organs.png", byteArrayOf(3, 1, 4, 1, 5)))
        assertEquals(1, store.importCollection(plan(media), 1L).addedMedia)
        val again = store.importCollection(plan(media), 2L)
        assertEquals(0, again.addedMedia)
        assertEquals(0, again.renamedMedia)
        driver.close()
    }
}

private class CountingMediaCache : MediaCache {
    private val values = mutableMapOf<String, ByteArray>()
    val reads = mutableListOf<String>()

    override fun read(filename: String): ByteArray? {
        reads += filename
        return values[filename]
    }
    override fun write(filename: String, bytes: ByteArray) { values[filename] = bytes.copyOf() }
    override fun delete(filename: String) { values.remove(filename) }
    override fun clear() { values.clear() }
}
