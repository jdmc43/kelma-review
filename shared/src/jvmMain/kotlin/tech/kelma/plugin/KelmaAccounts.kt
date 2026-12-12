package tech.kelma.plugin

/**
 * The Kelma accounts on this device, as the account menu lists them (capability `Accounts`). Each account has its own
 * collection and its own plugins: switching stops this plugin, which runs again only where it is installed.
 */
interface KelmaAccounts {
    fun list(): List<KelmaAccount>

    /** The account open now, or null when none is (Kelma used without an account). */
    fun active(): KelmaAccount?

    /** Opens [account] as the account menu does; false when it isn't on this device. */
    fun switchTo(account: KelmaAccount): Boolean

    /** Syncs the open account as Sync does, and returns once it's done; fails with the reason when it can't. */
    fun sync()
}

/** An account: the name it signs in with, and its server. */
data class KelmaAccount(val username: String, val server: String)
