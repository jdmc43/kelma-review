package tech.kelma.app

import kotlinx.coroutines.CompletableDeferred
import tech.kelma.plugin.KelmaAccount
import tech.kelma.plugin.KelmaAccounts
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind

/** [KelmaAccounts] (capability `Accounts`): the accounts the app lists, switched and synced as the app does. */
internal class PluginAccountsBridge(
    private val ui: PluginUi?,
    private val capabilities: Set<PluginCapability>,
) : KelmaAccounts {
    override fun list(): List<KelmaAccount> = accounts { ui -> ui.shown.value.accounts.map { it.toKelma() } }

    override fun active(): KelmaAccount? = accounts { it.shown.value.activeAccount?.toKelma() }

    override fun switchTo(account: KelmaAccount): Boolean = accounts { ui ->
        val choice = ui.shown.value.accounts.firstOrNull { it.toKelma() == account }
        choice?.let { ui.request(PluginRequest.SwitchAccount(it)) } != null
    }

    override fun sync() = accounts { ui ->
        val done = CompletableDeferred<String?>()
        ui.request(PluginRequest.Sync(done))
        done.await()?.let { throw KelmaPluginException(Kind.Unavailable, it) }
        Unit
    }

    private fun <T> accounts(block: suspend (PluginUi) -> T): T = pluginCall(capabilities, PluginCapability.Accounts) {
        block(ui ?: throw KelmaPluginException(Kind.Unavailable, "Kelma's accounts aren't available"))
    }
}

private fun LocalAccountChoice.toKelma() = KelmaAccount(username, endpoint)
