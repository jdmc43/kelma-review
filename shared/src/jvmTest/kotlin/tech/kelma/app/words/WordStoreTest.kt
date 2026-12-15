package tech.kelma.app.words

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
import tech.kelma.app.KelmaSyncClient
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A learner's words on this device and their sync with KelmaSync (WordStore, syncWords, KelmaSyncWordApi). */
class WordStoreTest {
    private fun store(): WordStore {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        return WordStore(KelmaDatabase(driver))
    }

    private var ids = 0
    private fun op(op: String, lemma: String, language: String = "de", state: String? = null, at: Long? = null, note: String? = null, how: String? = null, meaning: String? = null, source: String? = null, headword: String? = null) =
        WordOperation("00000000-0000-4000-8000-%012d".format(++ids), op, language, lemma, state = state, at = at, note = note, how = how, meaning = meaning, source = source, headword = headword)

    /** KelmaSync, in memory: its tables per language, applying operations by the same rules. */
    private class FakeKelmaSync : WordSyncApi {
        val tables = mutableMapOf<String, WordTables>()
        var clock = 0
        val history = mutableMapOf<String, MutableList<Pair<Int, WordDataResponse>>>()
        val seen = mutableSetOf<String>()
        val requests = mutableListOf<String>()

        override suspend fun wordOperations(token: String, operations: List<WordOperation>): WordOperationsResponse {
            requests += "ops ${operations.size}"
            val results = operations.map { op ->
                val error = op.error()
                when {
                    error.isNotEmpty() -> WordOperationResult(op.id, error = error)
                    op.id in seen -> WordOperationResult(op.id, duplicate = true)
                    else -> {
                        seen += op.id
                        val applied = tables.getOrPut(op.language) { WordTables() }.apply(op)
                        clock++
                        WordOperationResult(op.id, applied = applied)
                    }
                }
            }
            return WordOperationsResponse("t$clock", results)
        }

        override suspend fun wordData(token: String, language: String, since: String?): WordDataResponse {
            requests += "data $language ${since ?: "-"}"
            val data = tables[language]?.data() ?: WordData()
            // Snapshot or changes: this fake sends everything live (merging it again changes nothing) plus removals
            // since the cursor are not tracked, so the tests below remove through a snapshot.
            return WordDataResponse("t$clock", language, data.marks, data.links, data.forms, data.userLemmas, data.meanings)
        }

        override suspend fun wordLanguages(token: String): WordLanguagesResponse {
            requests += "languages"
            return WordLanguagesResponse(tables.keys.map { WordLanguageCount(it, 1) })
        }
    }

    @Test
    fun theWordsInForceAreKelmaSyncsRowsWithThisDevicesOperationsOnTop() {
        val store = store()
        store.applyPulled("de", WordDataResponse("t1", marks = listOf(WordMark("de:Haus", "stable", 10))), snapshot = true)
        store.record(listOf(op("mark", "de:Haus", state = "inreview", at = 5)), nowMillis = 1)
        assertEquals("stable", store.effective("de").marks.single().state, "an older mark changes nothing")
        store.record(listOf(op("mark", "de:Haus", state = "ignored", at = 20), op("link", "de:Katze", note = "n1", how = "card-maker", at = 21)), nowMillis = 2)
        assertEquals("ignored", store.effective("de").marks.single().state)
        assertEquals(listOf(WordLink("de:Katze", "n1", "card-maker", 21)), store.effective("de").links)
        assertEquals(emptyList(), store.effective("es").marks, "per language")
        assertEquals("t1", store.cursor("de"))
    }

    @Test
    fun syncSendsTheOperationsThenPullsEachLanguageAndTheConfirmedOperationsGo() = runBlocking {
        val store = store()
        val server = FakeKelmaSync()
        server.wordOperations("x", listOf(op("mark", "ar:كِتَاب", language = "ar", state = "stable", at = 1)))
        store.addLanguage("es", 1)
        store.record(listOf(op("mark", "de:Haus", state = "memorizing", at = 3), op("setMeaning", "de:Haus", meaning = "house", source = "you")), 4)

        val report = syncWords(server, store, "token", setOf(WordsSyncCapability))

        assertEquals(2, report?.uploaded)
        assertEquals(setOf("ar", "de", "es"), report?.languages?.toSet())
        assertEquals(emptyList(), store.pending(), "sent")
        assertEquals("memorizing", store.synced("de").marks.single().state, "KelmaSync's rows now")
        assertEquals("house", store.synced("de").meanings.single().meaning)
        assertEquals("stable", store.effective("ar").marks.single().state, "another device's language arrived")
        assertTrue(server.requests.contains("data de -"), "a snapshot the first time")

        syncWords(server, store, "token", setOf(WordsSyncCapability))
        assertTrue(server.requests.any { it.startsWith("data de t") }, "then changes since the cursor: ${server.requests}")
    }

    @Test
    fun anOperationKelmaSyncRefusesIsDroppedAndAnOlderServerIsSkipped() = runBlocking {
        val store = store()
        val server = FakeKelmaSync()
        store.record(listOf(op("mark", "de:Haus", state = "stable", at = 3)), 1)
        assertNull(syncWords(server, store, "token", emptySet()), "no words_v1: skipped")
        assertEquals(1, store.pending().size, "it waits")

        // (A refusal the device can't predict: the fake refuses what its rules refuse; here a forged one.)
        val refusing = object : WordSyncApi by server {
            override suspend fun wordOperations(token: String, operations: List<WordOperation>) =
                WordOperationsResponse("t9", operations.map { WordOperationResult(it.id, error = "lemma is required") })
        }
        val report = syncWords(refusing, store, "token", setOf(WordsSyncCapability))
        assertEquals(listOf("mark: lemma is required"), report?.refused)
        assertEquals(emptyList(), store.pending())
        assertEquals(emptyList(), store.effective("de").marks)
    }

    @Test
    fun aDeletedNotesLinksGoAndRedownloadKeepsThePendingOperations() {
        val store = store()
        store.applyPulled("de", WordDataResponse("t1", links = listOf(WordLink("de:Haus", "n1", "card-maker", 1), WordLink("de:Haus", "n2", "linker", 2))), snapshot = true)
        store.applyPulled("de", WordDataResponse("t2", removedNotes = listOf("n1")), snapshot = false)
        assertEquals(listOf("n2"), store.synced("de").links.map { it.note })
        store.record(listOf(op("mark", "de:Katze", state = "stable", at = 1)), 1)
        store.clearDownloaded()
        assertNull(store.cursor("de"))
        assertEquals(emptyList(), store.synced("de").links)
        assertEquals(1, store.pending().size)
        store.clear()
        assertEquals(emptyList(), store.pending())
    }

    @Test
    fun theClientCallsKelmaSyncsWordEndpoints() = runBlocking {
        val requests = mutableListOf<String>()
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
        val engine = MockEngine { request ->
            val body = (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            requests += "${request.method.value} ${request.url.encodedPath}?${request.url.encodedQuery} $body".trim()
            val answer = when (request.url.encodedPath) {
                "/v2/words/ops" -> """{"serverTime":"t2","results":[{"id":"00000000-0000-4000-8000-000000000001","applied":true}]}"""
                "/v2/words/languages" -> """{"languages":[{"language":"de","lemmas":3}]}"""
                else -> """{"serverTime":"t1","language":"de","marks":[{"lemma":"de:Haus","state":"stable","at":5}],"links":[],"forms":[],"userLemmas":[],"meanings":[],"cards":[]}"""
            }
            respond(answer, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = KelmaSyncClient(endpoint = "https://sync.test", httpClient = HttpClient(engine) { install(ContentNegotiation) { json(json) } })
        val api = checkNotNull(client.wordSync)
        assertEquals("stable", api.wordData("tok", "de", null).marks.single().state)
        api.wordData("tok", "de", "t1")
        api.wordOperations("tok", listOf(WordOperation("00000000-0000-4000-8000-000000000001", "mark", "de", "de:Haus", state = "stable", at = 5)))
        assertEquals("de", api.wordLanguages("tok").languages.single().language)
        assertEquals("GET /v2/words/data?language=de", requests[0])
        assertEquals("GET /v2/words/data/changes?language=de&since=t1", requests[1])
        assertEquals(
            """POST /v2/words/ops? {"operations":[{"id":"00000000-0000-4000-8000-000000000001","op":"mark","language":"de","lemma":"de:Haus","state":"stable","at":5}]}""",
            requests[2],
            "only KelmaSync's fields (no nulls: it refuses unknown fields)",
        )
        assertEquals("GET /v2/words/languages?", requests[3])
    }

    @Test
    fun migration47AddsTheWordTables() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        listOf("sync_word_marks", "sync_word_links", "sync_word_forms", "sync_user_lemmas", "sync_word_meanings", "word_sync_state", "local_word_operations", "word_languages")
            .forEach { driver.execute(null, "DROP TABLE $it", 0) }
        KelmaDatabase.Schema.migrate(driver, 47, 48)
        val store = WordStore(KelmaDatabase(driver))
        store.record(listOf(op("mark", "de:Haus", state = "stable", at = 1)), 1)
        assertEquals(1, store.pending().size)
    }
}
