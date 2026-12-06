package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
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

/** KelmaSync's 401 to an authenticated request means "sign in again", whatever route answered it. */
class KelmaSyncTokenRejectionTest {
    @Test
    fun anAuthenticatedRequestAnswered401RejectsTheToken() = runBlocking {
        val client = client { unauthorized("unauthorized", "invalid or expired token") }

        val rejected = assertFailsWith<KelmaSyncTokenRejected> { client.pull("stale-token", SyncedCollection()) }

        assertEquals(
            "127.0.0.1:3211 no longer accepts this device's sign-in. Sign in again to keep syncing.",
            rejected.message,
        )
        assertFailsWith<KelmaSyncTokenRejected> { client.getRwkvStatus("stale-token") }
        client.close()
    }

    @Test
    fun aWrongPasswordAtSignInIsNotATokenRejection() = runBlocking {
        val client = client { unauthorized("invalid_credentials", "invalid username or password") }

        val failure = assertFailsWith<KelmaSyncException> { client.login("owner@example.org", "wrong") }

        assertFalse(failure is KelmaSyncTokenRejected)
        assertEquals("That email or password isn't right.", failure.message)
        client.close()
    }

    @Test
    fun otherFailuresKeepTheToken() = runBlocking {
        val client = client {
            respond(
                """{"error":"internal","message":"internal server error"}""",
                HttpStatusCode.InternalServerError,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val failure = assertFailsWith<KelmaSyncException> { client.pull("token", SyncedCollection()) }

        assertFalse(failure is KelmaSyncTokenRejected)
        client.close()
    }

    @Test
    fun aSyncCycleStopsWithTheRejection() = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        val client = client { unauthorized("unauthorized", "invalid or expired token") }

        val failure = runCatching { runSyncCycle(client, store, "stale-token", SyncedCollection()) }.exceptionOrNull()

        assertTrue(failure is KelmaSyncTokenRejected, "got $failure")
        client.close()
        driver.close()
    }

    private fun client(answer: MockRequestHandleScope.() -> HttpResponseData) =
        KelmaSyncClient(
            endpoint = "http://127.0.0.1:3211",
            httpClient = HttpClient(MockEngine { answer() }) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            },
        )

    private fun MockRequestHandleScope.unauthorized(error: String, message: String) = respond(
        """{"error":"$error","message":"$message"}""",
        HttpStatusCode.Unauthorized,
        headersOf(HttpHeaders.ContentType, "application/json"),
    )
}
