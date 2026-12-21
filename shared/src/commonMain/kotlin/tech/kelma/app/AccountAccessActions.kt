package tech.kelma.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Continue with Apple / Google (ProviderSignIn.kt), and settling Apple's hidden email. */
data class ProviderSignInActions(
    val signIn: (SignInProvider) -> Unit = {},
    val createPendingAccount: () -> Unit = {},
    val cancelPending: () -> Unit = {},
    /** Asks Apple or Google again, to confirm deleting the account or to sign the assistant in. */
    val confirm: suspend (SignInProvider) -> ProviderAnswer = { ProviderAnswer.Cancelled },
)

internal data class AccountAccessCallbacks(
    val signIn: (username: String, password: String, endpoint: String) -> Unit,
    val providers: ProviderSignInActions,
    val registerAccount: (String, String) -> Unit,
    val requestPasswordReset: (String) -> Unit,
    val clearFeedback: () -> Unit,
    val selectAccount: (LocalAccountChoice) -> Unit,
    val leaveAccount: () -> Unit,
)

@Suppress("LongParameterList")
internal fun accountAccessCallbacks(
    state: AppState,
    accountRegistry: LocalAccountRegistry,
    login: suspend (endpoint: String, username: String, password: String) -> LoginResponse,
    accountService: KelmaAccountService,
    scope: CoroutineScope,
    setPendingSignIn: (PendingAccountSignIn?) -> Unit,
    setOpeningSavedAccount: (Boolean) -> Unit,
    setDatabaseName: (String) -> Unit,
    loginWithCode: suspend (endpoint: String, code: String) -> CodeLoginResponse = ::syncLoginWithCode,
    launchProvider: suspend (SignInProvider) -> ProviderAnswer = { ProviderAnswer.Cancelled },
    /** Keeps kelma.tech's own token from a sign-in with Apple or Google (for the assistant). */
    keepKelmaToken: suspend (email: String, token: String) -> Unit = { _, _ -> },
): AccountAccessCallbacks {
    fun completeSignIn(endpoint: String, username: String, auth: LoginResponse, notice: String? = null) {
        // Each account belongs to the server it signed in to; the same
        // username on another server is a separate local account.
        val targetDatabase = accountRegistry.activate(endpoint, username)
        state.clearDisplayedAccount()
        state.token.value = auth.token
        setPendingSignIn(PendingAccountSignIn(username, auth, endpoint, notice))
        state.showSignIn.value = false
        state.destination.value = CollectionDestination.Sync
        state.restored.value = false
        setDatabaseName(targetDatabase)
    }

    // Adds the waiting Apple sign-in to the account being signed in to: what to say when it couldn't be.
    suspend fun addPending(link: suspend (String) -> Unit): String? {
        val pending = state.providerPending.value ?: return null
        state.providerPending.value = null
        return try {
            link(pending)
            null
        } catch (exception: Exception) {
            "You're signed in, but Apple wasn't added to this account: " +
                exception.userMessage("try it again from Account on kelmaimmersion.com").trimEnd('.') + "."
        }
    }
    val signIn: (String, String, String) -> Unit = signIn@{ username, password, requestedEndpoint ->
        if (state.working.value || !state.restored.value) return@signIn
        val endpoint = try {
            SyncServerAddress.normalize(requestedEndpoint)
        } catch (invalid: IllegalArgumentException) {
            state.error.value = invalid.message
            return@signIn
        }
        state.working.value = true
        state.error.value = null
        state.accountAccessMessage.value = null
        state.syncMessage.value = null
        scope.launch {
            try {
                val auth = login(endpoint, username, password)
                // Apple's hidden email waiting: it signs in to this account from now on.
                val notice = if (endpoint == DefaultKelmaSyncEndpoint) {
                    addPending { accountService.linkPending(username, password, it) }
                } else {
                    null
                }
                completeSignIn(endpoint, username, auth, notice)
            } catch (exception: Exception) {
                state.error.value = exception.userMessage(
                    "Could not connect to ${SyncServerAddress.label(endpoint)}",
                    SyncServerAddress.label(endpoint),
                )
                state.working.value = false
            }
        }
    }

    // A one-time code from Continue with Apple / Google: KelmaSync's sign-in for the account it names. A pending
    // Apple sign-in (when this was its "I already have an account") is added to that account.
    suspend fun signInWithCode(code: String, linkPending: Boolean) {
        val auth = loginWithCode(DefaultKelmaSyncEndpoint, code)
        val notice = if (linkPending) addPending { accountService.linkPendingWithToken(auth.kelmaToken, it) } else null
        state.providerPending.value = null
        // (The assistant's sign-in is a convenience: failing to keep it never stops this one.)
        runCatching { keepKelmaToken(auth.username, auth.kelmaToken) }
        completeSignIn(DefaultKelmaSyncEndpoint, auth.username, LoginResponse(auth.token, auth.clientId), notice)
    }

    fun launchProviderWork(work: suspend () -> Unit) {
        if (state.working.value || !state.restored.value) return
        state.working.value = true
        state.error.value = null
        state.accountAccessMessage.value = null
        scope.launch {
            try {
                work()
            } catch (exception: Exception) {
                state.error.value = exception.userMessage("Could not sign in")
                state.working.value = false
            }
        }
    }
    val providers = ProviderSignInActions(
        signIn = { provider ->
            launchProviderWork {
                when (val answer = launchProvider(provider)) {
                    is ProviderAnswer.Code -> signInWithCode(answer.code, linkPending = true)
                    is ProviderAnswer.Pending -> {
                        state.providerPending.value = answer.token
                        state.working.value = false
                    }
                    is ProviderAnswer.Failed -> {
                        state.error.value = answer.message
                        state.working.value = false
                    }
                    ProviderAnswer.Cancelled -> state.working.value = false
                }
            }
        },
        createPendingAccount = {
            val pending = state.providerPending.value
            if (pending != null) launchProviderWork { signInWithCode(accountService.createFromPending(pending), linkPending = false) }
        },
        cancelPending = { state.providerPending.value = null },
        confirm = launchProvider,
    )

    fun launchRequest(request: suspend () -> String) {
        if (state.working.value || !state.restored.value) return
        state.working.value = true
        state.error.value = null
        state.accountAccessMessage.value = null
        scope.launch {
            try {
                state.accountAccessMessage.value = request()
            } catch (exception: Exception) {
                state.error.value = exception.userMessage("The account request could not be completed")
            } finally {
                state.working.value = false
            }
        }
    }

    val registerAccount: (String, String) -> Unit = { email, password ->
        launchRequest { accountService.register(email, password) }
    }
    val requestPasswordReset: (String) -> Unit = { email ->
        launchRequest { accountService.requestPasswordReset(email) }
    }
    val clearFeedback = {
        state.error.value = null
        state.accountAccessMessage.value = null
    }
    val selectAccount: (LocalAccountChoice) -> Unit = selectAccount@{ account ->
        if (state.working.value || !state.restored.value) return@selectAccount
        val targetDatabase = accountRegistry.databaseName(account.endpoint, account.username)
        if (targetDatabase == null) {
            state.error.value = "This saved account is no longer available on this device."
            return@selectAccount
        }
        state.working.value = true
        state.error.value = null
        state.accountAccessMessage.value = null
        state.syncMessage.value = null
        accountRegistry.activate(account.endpoint, account.username)
        setPendingSignIn(null)
        setOpeningSavedAccount(true)
        state.clearDisplayedAccount()
        state.showSignIn.value = true
        state.restored.value = false
        setDatabaseName(targetDatabase)
    }
    val leaveAccount: () -> Unit = leaveAccount@{
        if (state.working.value || !state.restored.value) return@leaveAccount
        state.working.value = true
        accountRegistry.deactivate()
        setPendingSignIn(null)
        setOpeningSavedAccount(false)
        state.clearDisplayedAccount()
        state.error.value = null
        state.accountAccessMessage.value = null
        state.syncMessage.value = null
        state.showSignIn.value = true
        state.restored.value = false
        setDatabaseName(GuestCollectionDatabaseName)
    }
    return AccountAccessCallbacks(
        signIn,
        providers,
        registerAccount,
        requestPasswordReset,
        clearFeedback,
        selectAccount,
        leaveAccount,
    )
}

/** KelmaSync's password sign-in on this server (a client of its own, closed after). */
internal suspend fun syncLogin(endpoint: String, username: String, password: String): LoginResponse {
    val client = KelmaSyncClient(endpoint = endpoint)
    try {
        return client.login(username, password)
    } finally {
        client.close()
    }
}

/** KelmaSync's sign-in with kelma.tech's one-time code (Continue with Apple / Google). */
internal suspend fun syncLoginWithCode(endpoint: String, code: String): CodeLoginResponse {
    val client = KelmaSyncClient(endpoint = endpoint)
    try {
        return client.loginWithCode(code)
    } finally {
        client.close()
    }
}
