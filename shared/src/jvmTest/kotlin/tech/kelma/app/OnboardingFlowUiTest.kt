package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import tech.kelma.db.KelmaDatabase
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The app-level onboarding: first run on a new install only, and the answer carried into an account. */
@OptIn(ExperimentalTestApi::class)
class OnboardingFlowUiTest {
    @Test
    fun aNewInstallAsksHowToStartAndAnAnswerIsAskedOnce() = runComposeUiTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        val registry = LocalAccountRegistry(MemoryRegistryStorage())
        val state = AppState()
        val host = AtomicReference<OnboardingHost>()
        setContent { host.set(rememberOnboarding(store, state, registry, NoPreferencesServer)) }
        waitForIdle()
        assertFalse(state.firstRun.value, "nothing is asked before the collection is open")
        state.restored.value = true
        waitUntil(timeoutMillis = 5_000) { state.firstRun.value }

        val flows = OnboardingFlows(state, store, kotlinx.coroutines.MainScope(), registry, host.get()) {}
        flows.firstRunActions.onSkip()
        assertFalse(state.firstRun.value)
        assertEquals(StartChoice.Skipped, registry.startChoice(), "kept on the device, so it isn't asked again")
        waitUntil(timeoutMillis = 5_000) { store.preferences.load().string(OnboardingKeys.Start) == "skipped" }
        assertFalse(OnboardingState(store.preferences.load()).showAdvancedOptions)
        driver.close()
    }

    private class MemoryRegistryStorage : LocalAccountRegistryStorage {
        private var value: String? = null
        override fun read(): String? = value
        override fun write(value: String) {
            this.value = value
        }
    }

    private object NoPreferencesServer : KelmaSyncService {
        override suspend fun login(username: String, password: String) = LoginResponse("token", "client")
        override suspend fun push(token: String, plan: SyncUploadPlan) = SyncPushResult()
        override suspend fun pull(token: String, current: SyncedCollection) = PullReport(current, 0, 0)
    }
}
