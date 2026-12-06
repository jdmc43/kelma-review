package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Onboarding progress is kept per account and follows the learner to their other devices through KelmaSync. */
class AccountPreferencesSyncTest {
    @Test
    fun theGuidedReviewAndTipsFollowTheLearnerToTheirOtherDevice() = runBlocking {
        val server = PreferenceServer()
        withSignedInStore { desktop ->
            withSignedInStore { phone ->
                desktop.preferences.set(
                    mapOf(
                        OnboardingKeys.Start to JsonPrimitive("new"),
                        OnboardingKeys.TourOn to JsonPrimitive(true),
                        OnboardingKeys.tourStep(TourStep.Reveal) to JsonPrimitive(true),
                        OnboardingKeys.tourStep(TourStep.Rate) to JsonPrimitive(true),
                        OnboardingKeys.tip(Tip.DeckGear) to JsonPrimitive(true),
                    ),
                    nowMillis = 1_000,
                )
                runSyncCycle(server, desktop, "token", desktop.load().collection)
                assertTrue(desktop.preferences.load().pending.isEmpty(), "KelmaSync confirmed every value")
                assertEquals(1, server.patches)

                runSyncCycle(server, phone, "token", phone.load().collection)
                val onPhone = OnboardingState(phone.preferences.load())
                assertEquals(StartChoice.New, onPhone.start)
                assertEquals(TourStep.Due, onPhone.tourStep, "the phone continues the guided review where the desktop left it")
                assertTrue(onPhone.tipSeen(Tip.DeckGear), "and doesn't show a tip seen on the desktop")
                assertEquals(1, server.gets, "nothing pending on the phone: one GET")

                phone.preferences.set(mapOf(OnboardingKeys.Advanced to JsonPrimitive(true)), nowMillis = 2_000)
                desktop.preferences.set(mapOf(OnboardingKeys.Advanced to JsonPrimitive(false)), nowMillis = 1_500)
                runSyncCycle(server, phone, "token", phone.load().collection)
                runSyncCycle(server, desktop, "token", desktop.load().collection)
                assertTrue(OnboardingState(desktop.preferences.load()).showAdvancedOptions, "the newer choice wins on both")
                assertTrue(OnboardingState(phone.preferences.load()).showAdvancedOptions)
            }
        }
    }

    @Test
    fun aServerWithoutPreferencesKeepsThemOnTheDeviceAndAFailureNeverFailsTheSync() = runBlocking {
        withSignedInStore(capabilities = emptySet()) { store ->
            val server = PreferenceServer()
            store.preferences.set(mapOf(OnboardingKeys.tip(Tip.Maths) to JsonPrimitive(true)), nowMillis = 1_000)
            runSyncCycle(server, store, "token", store.load().collection)
            assertEquals(0, server.gets + server.patches, "older servers are never asked")
            assertEquals(setOf("tips.maths"), store.preferences.load().pending.keys, "still waiting on this device")
        }
        withSignedInStore { store ->
            val server = PreferenceServer(failing = true)
            store.preferences.set(mapOf(OnboardingKeys.tip(Tip.Maths) to JsonPrimitive(true)), nowMillis = 1_000)
            val messages = mutableListOf<SyncProgress>()
            runSyncCycle(server, store, "token", store.load().collection, onProgress = { messages += it })
            assertTrue(messages.any { it.level == SyncLogLevel.Warning && it.phase == "PREFERENCES" }, messages.toString())
            assertEquals(setOf("tips.maths"), store.preferences.load().pending.keys, "sent with the next sync")
        }
    }

    @Test
    fun preferencesSurviveRestartAndAChangeMadeDuringASyncStaysPending() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val first = AccountPreferencesStore(KelmaDatabase(driver))
        first.set(mapOf("tour.on" to JsonPrimitive(true)), nowMillis = 1_000)
        val sentAtThatTime = first.load().pending
        first.set(mapOf("tour.on" to JsonPrimitive(false)), nowMillis = 2_000)
        // KelmaSync confirms what was sent before the second change.
        first.reconcile(sentAtThatTime.mapValues { it.value.copy(pending = false) })
        val reopened = AccountPreferencesStore(KelmaDatabase(driver)).load()
        assertEquals(false, reopened.boolean("tour.on"))
        assertTrue(reopened.entries.getValue("tour.on").pending, "the newer change is still to be sent")
        driver.close()
    }

    @Test
    fun migration44AddsThePreferencesTable() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        driver.execute(null, "DROP TABLE account_preferences", 0)
        KelmaDatabase.Schema.migrate(driver, 44, 45)
        val store = AccountPreferencesStore(KelmaDatabase(driver))
        store.set(mapOf("options.advanced" to JsonPrimitive(false)), nowMillis = 5)
        assertEquals(false, store.load().boolean("options.advanced"))
        assertEquals(45L, KelmaDatabase.Schema.version)
        driver.close()
    }

    @Test
    fun theClientSpeaksKelmaSyncsPreferencesEndpoint() = runBlocking {
        val requests = mutableListOf<Pair<HttpMethod, String>>()
        val engine = MockEngine { request ->
            requests += request.method to ((request.body as? TextContent)?.text ?: "")
            assertEquals("/v2/preferences", request.url.encodedPath)
            assertEquals("Bearer token", request.headers[HttpHeaders.Authorization])
            respond(
                """{"preferences":{"tips.maths":{"value":true,"client_time":"2026-12-05T12:00:00.5Z","modified_at":"2026-12-05T12:00:01Z"},""" +
                    """"onboarding.start":{"value":"anki","client_time":"2026-12-05T11:00:00Z"}}}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val client = KelmaSyncClient(
            endpoint = "https://preferences.kelma.invalid",
            httpClient = HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } },
        )
        val received = client.patchAccountPreferences(
            "token",
            mapOf("tips.maths" to AccountPreference(JsonPrimitive(true), 1_764_936_000_500, pending = true)),
        )
        assertEquals(HttpMethod.Patch, requests.single().first)
        val body = Json.parseToJsonElement(requests.single().second).jsonObject
        assertEquals(setOf("preferences"), body.keys, "KelmaSync refuses unknown fields")
        assertEquals(
            Json.parseToJsonElement("""{"value":true,"client_time":"2025-12-05T12:00:00.500Z"}"""),
            body.getValue("preferences").jsonObject.getValue("tips.maths"),
        )
        assertEquals(JsonPrimitive("anki"), received.getValue("onboarding.start").value)
        assertEquals(epochMillisOf("2026-12-05T12:00:00.500Z"), received.getValue("tips.maths").clientTimeMillis)
        assertFalse(received.getValue("tips.maths").pending)
        assertEquals(2, client.getAccountPreferences("token").size)
        assertEquals(HttpMethod.Get, requests.last().first)
        client.close()
    }

    private fun epochMillisOf(text: String): Long = checkNotNull(rfc3339ToEpochMillis(text))

    private suspend fun withSignedInStore(
        capabilities: Set<String> = setOf(AccountPreferencesCapability),
        block: suspend (PersistentCollectionStore) -> Unit,
    ) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        store.saveSignedInState(
            StoredSyncAuth("token", "client", "https://preferences.kelma.invalid", "learner@example.com"),
            SyncedCollection(serverTime = "t0", capabilities = capabilities),
            1_000,
        )
        try {
            block(store)
        } finally {
            driver.close()
        }
    }
}

/** Keeps preferences like KelmaSync: newest client time wins per key, a tie keeps the stored value. */
private class PreferenceServer(private val failing: Boolean = false) : KelmaSyncService {
    private val stored = mutableMapOf<String, AccountPreference>()
    var gets = 0
    var patches = 0

    override suspend fun login(username: String, password: String) = LoginResponse("token", "client")

    override suspend fun pull(token: String, current: SyncedCollection) =
        PullReport(current.copy(serverTime = "t${gets + patches + 1}"), downloaded = 0, removed = 0)

    override suspend fun push(token: String, plan: SyncUploadPlan) = SyncPushResult()

    override suspend fun getAccountPreferences(token: String): Map<String, AccountPreference> {
        if (failing) throw KelmaSyncException("Preferences download failed (503)")
        gets++
        return stored.toMap()
    }

    override suspend fun patchAccountPreferences(
        token: String,
        changes: Map<String, AccountPreference>,
    ): Map<String, AccountPreference> {
        if (failing) throw KelmaSyncException("Preferences upload failed")
        patches++
        changes.forEach { (key, change) ->
            val current = stored[key]
            if (current == null || current.clientTimeMillis < change.clientTimeMillis) stored[key] = change.copy(pending = false)
        }
        return stored.toMap()
    }
}
