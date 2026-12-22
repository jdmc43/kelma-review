package tech.kelma.app

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.DefaultAssistantKelmaEndpoint
import tech.kelma.app.assistant.InMemoryAssistantSettingsStorage
import tech.kelma.app.assistant.forgetKelmaToken
import tech.kelma.app.assistant.keepKelmaToken
import tech.kelma.app.assistant.kelmaAssistantVaultKey

/** Accounts made with Apple or Google have no password: deleting them, the assistant's sign-in, and adding Apple. */
class PasswordlessAccountTest {
    private val requests = mutableListOf<String>()

    private fun client(codeSignsIn: String = "ada@example.org") = KelmaAccountClient(
        "https://kelma.test/async",
        HttpClient(
            MockEngine { request ->
                val path = request.url.encodedPath.removePrefix("/async")
                requests += "$path ${request.headers["Authorization"].orEmpty()} ${request.body.toByteArray().decodeToString()}".trim()
                val body = when (path) {
                    "/anon/redeem_sign_in_code" -> """{"token":"jwt","email":"$codeSignsIn"}"""
                    else -> "{}"
                }
                respond(body, HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
            },
        ) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } },
    )

    @Test
    fun appleOrGoogleConfirmsDeletingTheirOwnAccount() = runTest {
        client().deleteAccountWithCode("Ada@Example.org", "code-1")
        assertEquals("/anon/redeem_sign_in_code  {\"code\":\"code-1\"}", requests[0])
        assertEquals("/user/delete-account Bearer jwt {\"email\":\"ada@example.org\",\"confirm\":\"DELETE\"}", requests[1])
    }

    @Test
    fun aCodeForAnotherAccountDeletesNothing() = runTest {
        val refused = assertFailsWith<KelmaAccountException> {
            client(codeSignsIn = "someone.else@example.org").deleteAccountWithCode("ada@example.org", "code-1")
        }
        assertTrue("nothing was deleted" in refused.message.orEmpty())
        assertEquals(1, requests.size, "no deletion was asked for: $requests")
    }

    @Test
    fun theAccountsSignInSignsTheAssistantInUntilItLeaves() {
        val settings = InMemoryAssistantSettingsStorage()
        val vault = InMemoryCredentialVault()
        val key = kelmaAssistantVaultKey(DefaultAssistantKelmaEndpoint, "ada@example.org")
        keepKelmaToken(settings, vault, "Ada@Example.org", "jwt")
        assertEquals("jwt", vault.read(key))
        assertEquals("ada@example.org", settings.loadAssistantSettings().kelmaEmail)
        forgetKelmaToken(settings, vault, "ada@example.org", signedOutOnly = true)
        assertNull(vault.read(key))
        assertEquals("", settings.loadAssistantSettings().kelmaEmail)
    }

    @Test
    fun anAssistantWithItsOwnKelmaAccountIsLeftAlone() {
        val own = kelmaAssistantVaultKey(DefaultAssistantKelmaEndpoint, "own@example.org")
        val settings = InMemoryAssistantSettingsStorage(AssistantDeviceSettings(kelmaEmail = "own@example.org"))
        val vault = InMemoryCredentialVault().apply { write(own, "own-jwt") }
        keepKelmaToken(settings, vault, "ada@example.org", "jwt")
        assertEquals("own@example.org", settings.loadAssistantSettings().kelmaEmail)
        forgetKelmaToken(settings, vault, "own@example.org", signedOutOnly = true)
        assertEquals("own-jwt", vault.read(own), "it signed in itself: signing the account out keeps it")
        forgetKelmaToken(settings, vault, "own@example.org", signedOutOnly = false)
        assertNull(vault.read(own), "the account was removed or deleted")
    }

    @Test
    fun aSignInWhereAppleCouldNotBeAddedStillSignsInAndSaysSo() {
        val state = AppState().apply { restored.value = true; providerPending.value = "pending-apple" }
        var pendingSignIn: PendingAccountSignIn? = null
        val kept = mutableListOf<String>()
        val callbacks = accountAccessCallbacks(
            state = state,
            accountRegistry = LocalAccountRegistry(PasswordlessRegistry()),
            login = { _, _, _ -> error("not used") },
            accountService = RefusingAccounts,
            scope = CoroutineScope(Dispatchers.Unconfined),
            setPendingSignIn = { pendingSignIn = it },
            setOpeningSavedAccount = {},
            setDatabaseName = {},
            loginWithCode = { _, code -> CodeLoginResponse("sync-$code", "client", "ada@example.org", "kelma-jwt") },
            launchProvider = { ProviderAnswer.Code("g") },
            keepKelmaToken = { email, token -> kept += "$email $token" },
        )
        callbacks.providers.signIn(SignInProvider.Google)
        assertEquals("sync-g", state.token.value)
        assertEquals(listOf("ada@example.org kelma-jwt"), kept)
        val notice = pendingSignIn?.notice.orEmpty()
        assertTrue("already signs in to another Kelma account" in notice, notice)
    }
}

private class PasswordlessRegistry : LocalAccountRegistryStorage {
    private var value: String? = null
    override fun read(): String? = value
    override fun write(value: String) {
        this.value = value
    }
}

private object RefusingAccounts : KelmaAccountService {
    override suspend fun register(email: String, password: String): String = error("not used")
    override suspend fun requestPasswordReset(email: String): String = error("not used")
    override suspend fun deleteAccount(email: String, password: String) = error("not used")
    override suspend fun linkPendingWithToken(kelmaToken: String, pending: String): Unit =
        throw KelmaAccountException("That Apple account already signs in to another Kelma account.")
    override fun close() = Unit
}
