package tech.kelma.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Continue with Apple / Google: the start address, the answer, the computer's loopback, and the sign-in itself. */
class ProviderSignInTest {
    @Test
    fun theStartAddressNamesTheAppOrTheComputersPort() {
        assertEquals(
            "https://kelma.tech/async/anon/oauth/google/start?site=review-app&legal=$KelmaAccountLegalConsentVersion",
            providerStartUrl("https://kelma.tech/async/", SignInProvider.Google),
        )
        assertEquals(
            "https://kelma.tech/async/anon/oauth/apple/start?site=review-desktop&legal=$KelmaAccountLegalConsentVersion&port=51234",
            providerStartUrl("https://kelma.tech/async", SignInProvider.Apple, 51234),
        )
    }

    @Test
    fun theAnswerIsACodeAPendingSignInAReasonOrNothing() {
        assertEquals(ProviderAnswer.Code("abc"), providerAnswerFrom("kelma-review://signin?code=abc"))
        assertEquals(ProviderAnswer.Pending("p.q"), providerAnswerFrom("/signin?link=p.q"))
        assertEquals(ProviderAnswer.Failed("Google did not sign you in."), providerAnswerFrom("kelma-review://signin?error=Google+did+not+sign+you+in."))
        assertEquals(ProviderAnswer.Cancelled, providerAnswerFrom("kelma-review://signin"))
    }

    @Test
    fun theComputersLoopbackTakesTheAnswerAndClosesTheTab() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 10_000
            var page = ""
            val browser = thread {
                (URI("http://127.0.0.1:${server.localPort}/signin?code=xyz").toURL().openConnection() as HttpURLConnection).run {
                    page = inputStream.bufferedReader().readText()
                }
            }
            assertEquals(ProviderAnswer.Code("xyz"), awaitLoopbackAnswer(server))
            browser.join(5_000)
            assertEquals(true, page.contains("You can close this tab"))
        }
    }

    @Test
    fun aCodeSignsInTheAccountItNamesAndAPendingAppleSignInWaitsThenJoinsTheNextSignIn() {
        val state = AppState().apply { restored.value = true }
        val registry = LocalAccountRegistry(ProviderTestRegistry())
        val service = RecordingAccounts()
        var answer: ProviderAnswer = ProviderAnswer.Pending("pending-apple")
        var pendingSignIn: PendingAccountSignIn? = null
        val callbacks = accountAccessCallbacks(
            state = state,
            accountRegistry = registry,
            login = { _, _, _ -> LoginResponse("sync-token", "client") },
            accountService = service,
            scope = CoroutineScope(Dispatchers.Unconfined),
            setPendingSignIn = { pendingSignIn = it },
            setOpeningSavedAccount = {},
            setDatabaseName = {},
            loginWithCode = { endpoint, code ->
                assertEquals(DefaultKelmaSyncEndpoint, endpoint)
                CodeLoginResponse("sync-$code", "client", "ada@example.org", "kelma-$code")
            },
            launchProvider = { answer },
        )

        callbacks.providers.signIn(SignInProvider.Apple)
        assertEquals("pending-apple", state.providerPending.value)
        assertNull(state.token.value)

        // "I already have a Kelma account", then Continue with Google: Apple is added to that account.
        answer = ProviderAnswer.Code("google-code")
        callbacks.providers.signIn(SignInProvider.Google)
        assertEquals(listOf("kelma-google-code pending-apple"), service.links)
        assertNull(state.providerPending.value)
        assertEquals("sync-google-code", state.token.value)
        assertEquals("ada@example.org", pendingSignIn?.username)
        assertEquals("ada@example.org", registry.activeAccount()?.username)

        // Or a password sign-in.
        state.working.value = false
        state.restored.value = true
        state.providerPending.value = "pending-2"
        callbacks.signIn("bo@example.org", "secret", DefaultKelmaSyncEndpoint)
        assertEquals("bo@example.org secret pending-2", service.passwordLinks.single())
        assertNull(state.providerPending.value)
    }

    @Test
    fun aNewAccountFromThePendingSignIn() {
        val state = AppState().apply { restored.value = true; providerPending.value = "pending-apple" }
        val service = RecordingAccounts()
        val callbacks = accountAccessCallbacks(
            state = state,
            accountRegistry = LocalAccountRegistry(ProviderTestRegistry()),
            login = { _, _, _ -> error("not used") },
            accountService = service,
            scope = CoroutineScope(Dispatchers.Unconfined),
            setPendingSignIn = {},
            setOpeningSavedAccount = {},
            setDatabaseName = {},
            loginWithCode = { _, code -> CodeLoginResponse("sync-$code", "client", "relay@privaterelay.appleid.com", "kelma") },
        )
        callbacks.providers.createPendingAccount()
        assertEquals(listOf("pending-apple"), service.created)
        assertEquals("sync-new-code", state.token.value)
        assertEquals(emptyList(), service.links, "nothing left to add to the new account")
    }
}

private class ProviderTestRegistry : LocalAccountRegistryStorage {
    private var value: String? = null
    override fun read(): String? = value
    override fun write(value: String) {
        this.value = value
    }
}

private class RecordingAccounts : KelmaAccountService {
    val links = mutableListOf<String>()
    val passwordLinks = mutableListOf<String>()
    val created = mutableListOf<String>()
    override suspend fun register(email: String, password: String): String = error("not used")
    override suspend fun requestPasswordReset(email: String): String = error("not used")
    override suspend fun deleteAccount(email: String, password: String) = error("not used")
    override suspend fun createFromPending(pending: String): String {
        created += pending
        return "new-code"
    }
    override suspend fun linkPending(email: String, password: String, pending: String) {
        passwordLinks += "$email $password $pending"
    }
    override suspend fun linkPendingWithToken(kelmaToken: String, pending: String) {
        links += "$kelmaToken $pending"
    }
    override fun close() = Unit
}
