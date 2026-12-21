package tech.kelma.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class AccountDeviceActions(
    val username: String?,
    /** The active account's KelmaSync server. */
    val endpoint: String?,
    val signOut: () -> Unit,
    val removeFromDevice: () -> Unit,
    val deleteKelmaAccount: (String) -> Unit,
    /** The same, confirmed with Apple or Google instead of a password. */
    val deleteKelmaAccountWith: (SignInProvider) -> Unit = {},
)

internal fun accountDeviceActions(
    accountRegistry: LocalAccountRegistry,
    accountService: KelmaAccountService,
    store: PersistentCollectionStore,
    pluginHost: PluginHost,
    scope: CoroutineScope,
    isWorking: () -> Boolean,
    isRestored: () -> Boolean,
    setWorking: (Boolean) -> Unit,
    setError: (String) -> Unit,
    setPluginHostState: (PluginHostState) -> Unit,
    leaveAccount: () -> Unit,
    confirmWith: suspend (SignInProvider) -> ProviderAnswer = { ProviderAnswer.Cancelled },
    /** Drops this account's kelma.tech token (the assistant's), [signedOutOnly] when only signing out. */
    forgetKelmaToken: suspend (email: String, signedOutOnly: Boolean) -> Unit = { _, _ -> },
): AccountDeviceActions {
    val activeAccount = accountRegistry.activeAccount()
    val signOut: () -> Unit = signOut@{
        if (isWorking() || !isRestored()) return@signOut
        setWorking(true)
        scope.launch {
            try {
                withContext(Dispatchers.Default) { store.signOutPreservingCollection() }
                activeAccount?.let { forgetKelmaToken(it.username, true) }
                setWorking(false)
                leaveAccount()
            } catch (exception: Exception) {
                setError(exception.userMessage("Could not sign out on this device"))
                setWorking(false)
            }
        }
    }
    val removeFromDevice: () -> Unit = remove@{
        val account = activeAccount
        if (isWorking() || !isRestored()) return@remove
        if (account == null) {
            setError("The active local account could not be identified")
            return@remove
        }
        setWorking(true)
        scope.launch {
            try {
                withContext(Dispatchers.Default) {
                    pluginHost.close()
                    store.clearAll()
                }
                forgetKelmaToken(account.username, false)
                accountRegistry.remove(account.endpoint, account.username)
                setPluginHostState(pluginHost.state())
                setWorking(false)
                leaveAccount()
            } catch (exception: Exception) {
                setError(exception.userMessage("Could not remove this account from the device"))
                setWorking(false)
            }
        }
    }
    // confirm deletes the account on kelma.tech; false when the person backed out.
    fun delete(confirm: suspend (LocalAccountRecord) -> Boolean) {
        val account = activeAccount
        if (isWorking() || !isRestored()) return
        if (account == null) {
            setError("The active Kelma account could not be identified")
            return
        }
        setWorking(true)
        scope.launch {
            try {
                if (!confirm(account)) {
                    setWorking(false)
                    return@launch
                }
                forgetKelmaToken(account.username, false)
                withContext(Dispatchers.Default) {
                    pluginHost.close()
                    store.clearAll()
                }
                accountRegistry.remove(account.endpoint, account.username)
                setPluginHostState(pluginHost.state())
                setWorking(false)
                leaveAccount()
            } catch (exception: Exception) {
                setError(exception.userMessage("Could not delete the Kelma account"))
                setWorking(false)
            }
        }
    }
    val deleteKelmaAccount: (String) -> Unit = { password ->
        delete { account ->
            accountService.deleteAccount(account.username, password)
            true
        }
    }
    val deleteKelmaAccountWith: (SignInProvider) -> Unit = { provider ->
        delete { account ->
            when (val answer = confirmWith(provider)) {
                is ProviderAnswer.Code -> {
                    accountService.deleteAccountWithCode(account.username, answer.code)
                    true
                }
                is ProviderAnswer.Pending ->
                    throw KelmaAccountException("That ${provider.label} account doesn't sign in to this Kelma account, so nothing was deleted.")
                is ProviderAnswer.Failed -> throw KelmaAccountException(answer.message)
                ProviderAnswer.Cancelled -> false
            }
        }
    }
    return AccountDeviceActions(
        activeAccount?.username,
        activeAccount?.endpoint,
        signOut,
        removeFromDevice,
        deleteKelmaAccount,
        deleteKelmaAccountWith,
    )
}
