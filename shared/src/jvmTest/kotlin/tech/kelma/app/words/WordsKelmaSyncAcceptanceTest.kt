package tech.kelma.app.words

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import tech.kelma.app.KelmaSyncClient
import tech.kelma.app.defaultHttpClient
import tech.kelma.db.KelmaDatabase
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Against a real KelmaSync and the lexicon's real release: KELMA_WORDS_SYNC_URL=http://localhost:8099
 * KELMA_WORDS_SYNC_SECRET=… ./gradlew :shared:jvmTest --tests '*WordsKelmaSyncAcceptanceTest'. Skipped otherwise.
 */
class WordsKelmaSyncAcceptanceTest {
    private val server = System.getenv("KELMA_WORDS_SYNC_URL")
    private val secret = System.getenv("KELMA_WORDS_SYNC_SECRET")

    private fun token(email: String): String {
        val request = HttpRequest.newBuilder(URI("$server/v2/internal/token"))
            .header("content-type", "application/json").header("x-internal-secret", secret)
            .POST(HttpRequest.BodyPublishers.ofString("""{"email":"$email"}""")).build()
        val body = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).body()
        return Json.parseToJsonElement(body).jsonObject.getValue("hkey").jsonPrimitive.content
    }

    @Test
    fun wordsSyncWithKelmaSyncAndTheNetComesFromTheRelease() = runBlocking {
        if (server.isNullOrBlank() || secret.isNullOrBlank()) return@runBlocking
        val token = token("kr-words-${System.currentTimeMillis()}@kelma.test")
        val client = KelmaSyncClient(endpoint = server)
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = WordStore(KelmaDatabase(driver))
        val now = System.currentTimeMillis()
        store.record(
            listOf(
                WordOperation(UUID.randomUUID().toString(), "mark", "de", "de:Haus", state = "memorizing", at = now),
                WordOperation(UUID.randomUUID().toString(), "setMeaning", "de", "de:Haus", meaning = "house", source = "you"),
            ),
            now,
        )
        val capabilities = setOf(WordsSyncCapability)
        val first = syncWords(client.wordSync, store, token, capabilities)
        assertEquals(2, first?.uploaded)
        assertEquals("memorizing", store.synced("de").marks.single().state, "KelmaSync's row, pulled back")
        assertEquals(emptyList(), store.pending())

        // Another device (the Immersion apps) marks a word; this device's next sync brings it.
        client.wordSync.wordOperations(token, listOf(WordOperation(UUID.randomUUID().toString(), "mark", "de", "de:gehen", state = "stable", at = now + 1)))
        syncWords(client.wordSync, store, token, capabilities)
        assertEquals(setOf("de:Haus", "de:gehen"), store.effective("de").marks.map { it.lemma }.toSet())

        // The net from the lexicon's GitHub release, as the app downloads it.
        val http = defaultHttpClient()
        val lexicon = WordLexicon({ null }, { _, _ -> }, { url -> http.get(url).readRawBytes() })
        val net = lexicon.net("de")
        assertEquals(
            listOf("Haus", "Hauses", "Häuser", "Hause", "Häusern", "Hauß"),
            net.formsOf("Haus").map { it.form },
            "since v2026.12.14-3: Haus's whole table (its own cells first), no diminutives",
        )
        assertTrue(net.isName("John"), "John is a name")
        val overview = wordsOverview("de", net, store.effective("de"))
        assertEquals(WordStage.Memorizing, overview.byId["de:Haus"]?.stage)
        assertEquals("house", overview.byId["de:Haus"]?.meaning)
        assertTrue((overview.coverage?.share ?: 0.0) > 0.0, "Haus and gehen count: ${overview.coverage}")
        http.close()
        client.close()
    }
}
