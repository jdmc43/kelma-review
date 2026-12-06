package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Opt-in: two devices of one account against a real KelmaSync with account preferences (for example a local
 * server from kelma_sync_2: KELMA_AUTH_MODE=local). Set KELMA_PREFERENCES_E2E_URL (http://localhost:8089) to run.
 * It registers a fresh account, so never point it at a production server.
 */
class AccountPreferencesKelmaSyncAcceptanceTest {
    private val endpoint = System.getenv("KELMA_PREFERENCES_E2E_URL")?.trimEnd('/')

    @Test
    fun theGuidedReviewAndTipsFollowTheLearnerThroughARealKelmaSync() = runBlocking {
        val url = endpoint ?: return@runBlocking
        val username = "onboarding-e2e-${currentEpochMillis()}@example.test"
        KelmaSyncClient(endpoint = url).use { client ->
            defaultHttpClient().use { http ->
                http.post("$url/v2/auth/register") {
                    contentType(ContentType.Application.Json)
                    setBody("""{"username":"$username","password":"onboarding-e2e"}""")
                }
            }
            val desktop = device(client, username)
            val phone = device(client, username)

            // The desktop learner finishes two steps of the guided review and sees the deck gear tip.
            desktop.preferences.set(
                mapOf(
                    OnboardingKeys.Start to JsonPrimitive("new"),
                    OnboardingKeys.Advanced to JsonPrimitive(false),
                    OnboardingKeys.TourOn to JsonPrimitive(true),
                    OnboardingKeys.tourStep(TourStep.Reveal) to JsonPrimitive(true),
                    OnboardingKeys.tourStep(TourStep.Rate) to JsonPrimitive(true),
                    OnboardingKeys.tip(Tip.DeckGear) to JsonPrimitive(true),
                ),
            )
            val desktopToken = desktop.load().auth?.token.orEmpty()
            runSyncCycle(client, desktop, desktopToken, desktop.load().collection)
            assertTrue(desktop.preferences.load().pending.isEmpty(), "KelmaSync confirmed them")

            // The phone, a separate sign-in of the same account, picks it up with its next sync.
            runSyncCycle(client, phone, phone.load().auth?.token.orEmpty(), phone.load().collection)
            val onPhone = OnboardingState(phone.preferences.load())
            assertEquals(TourStep.Due, onPhone.tourStep)
            assertTrue(onPhone.tipSeen(Tip.DeckGear))
            assertEquals(false, onPhone.showAdvancedOptions)

            // The phone turns advanced options on; the desktop follows.
            phone.preferences.set(mapOf(OnboardingKeys.Advanced to JsonPrimitive(true)))
            runSyncCycle(client, phone, phone.load().auth?.token.orEmpty(), phone.load().collection)
            runSyncCycle(client, desktop, desktopToken, desktop.load().collection)
            assertTrue(OnboardingState(desktop.preferences.load()).showAdvancedOptions)
            println("Account preferences E2E passed against $url as $username")
        }
    }

    private suspend fun device(client: KelmaSyncClient, username: String): PersistentCollectionStore {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        val login = client.login(username, "onboarding-e2e")
        val pulled = client.pull(login.token, SyncedCollection())
        store.saveSignedInState(StoredSyncAuth(login.token, login.clientId, checkNotNull(endpoint), username), pulled.collection)
        return store
    }
}
