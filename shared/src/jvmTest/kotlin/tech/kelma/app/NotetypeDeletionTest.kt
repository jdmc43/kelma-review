package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Deleting a note type no note uses: gone at once, deleted on KelmaSync with the next sync, confirmed by a pull. */
class NotetypeDeletionTest {
    private fun displayed(store: PersistentCollectionStore): SyncedCollection =
        store.load().let { it.collection.withLocalContent(it.localContent) }

    @Test
    fun anUnusedNoteTypeGoesAtOnceAndFromKelmaSyncWithTheNextSync() {
        val store = newStore()
        store.replaceCollection(downloaded(), nowMillis = 1_000L)
        val cloze = store.load().collection.notetypes.getValue(ClozeTypeId)
        store.contentEditor.saveNotetype(cloze.copy(definition = cloze.definition.withCss("x")), nowMillis = 1_500L)

        store.contentEditor.deleteNotetype(ClozeTypeId, nowMillis = 2_000L)

        assertFalse(ClozeTypeId in displayed(store).notetypes)
        val plan = store.prepareSyncUpload()
        assertEquals(listOf(ClozeTypeId), plan.notetypeDeletions)
        assertTrue(plan.notetypeEdits.isEmpty(), "its unsynced edit goes with it")

        store.applySyncPushResult(SyncPushResult(uploadedNotetypeDeletions = listOf(ClozeTypeId)))
        assertTrue(store.prepareSyncUpload().notetypeDeletions.isEmpty())
        assertFalse(ClozeTypeId in displayed(store).notetypes, "hidden until a pull confirms it")

        val confirmed = downloaded().let { it.copy(notetypes = it.notetypes - ClozeTypeId) }
        store.replaceCollection(confirmed, nowMillis = 3_000L)
        assertTrue(store.loadLocalContent().notetypeDeletions.isEmpty())
        assertFalse(ClozeTypeId in displayed(store).notetypes)
    }

    @Test
    fun aNoteTypeInUseOrBuiltInStays() {
        val store = newStore()
        store.replaceCollection(downloaded(), nowMillis = 1_000L)
        val used = assertFailsWith<IllegalArgumentException> { store.contentEditor.deleteNotetype(VocabTypeId) }
        assertEquals("Vocab can't be deleted while a note uses it", used.message)
        val builtIn = assertFailsWith<IllegalArgumentException> {
            store.contentEditor.deleteNotetype(NotetypeCatalog.BasicId)
        }
        assertEquals("Kelma's built-in note types can't be deleted", builtIn.message)
        assertTrue(store.prepareSyncUpload().notetypeDeletions.isEmpty())
        assertTrue(VocabTypeId in displayed(store).notetypes)
    }

    @Test
    fun theDeletionUploadsAfterTheNotes() = runBlocking {
        val requests = mutableListOf<String>()
        val engine = MockEngine { request ->
            requests += "${request.method.value} ${request.url.encodedPath}"
            val body = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            assertEquals(listOf(ClozeTypeId), TestJson.decodeFromString<BatchDeleteRequest>(body).notetypes)
            respond(
                TestJson.encodeToString(
                    BatchDeleteResponse.serializer(),
                    BatchDeleteResponse(requested = mapOf("notetypes" to 1), deleted = mapOf("notetypes" to 1)),
                ),
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val client = KelmaSyncClient(
            endpoint = "https://contract.kelma.invalid",
            httpClient = HttpClient(engine) { install(ContentNegotiation) { json(TestJson) } },
            mediaCache = NoOpMediaCache,
        )

        val result = client.push("token", SyncUploadPlan(notetypeDeletions = listOf(ClozeTypeId)))

        assertEquals(listOf("POST /v2/batch/delete"), requests)
        assertEquals(listOf(ClozeTypeId), result.uploadedNotetypeDeletions)
    }

    @Test
    fun migration46AddsTheNoteTypeDeletionOutbox() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        driver.execute(null, "DROP TABLE local_notetype_deletions", 0)
        KelmaDatabase.Schema.migrate(driver, 46, 47)
        val queries = KelmaDatabase(driver).kelmaQueries
        queries.insertLocalNotetypeDeletion(7L, 5L)
        assertEquals(listOf(7L), LocalNotetypeDeletionPersistence(queries).pendingUploads())
    }

    private companion object {
        val TestJson = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    }
}
