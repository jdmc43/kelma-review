package tech.kelma.app

/**
 * KelmaSync sign-in tokens in the [CredentialVault], one entry per server and client.
 *
 * A client id is unique only on its own server: an account copied to another server (a test or
 * self-hosted server seeded from Kelma's) can come back with the same id. Each entry is therefore
 * keyed by the server's canonical address as well, so a token saved for one server is never read
 * for, sent to, or removed by an account on another.
 */
internal class SyncTokenVault(private val vault: CredentialVault) {
    fun read(endpoint: String, clientId: String): String? =
        vault.read(syncTokenVaultKey(endpoint, clientId)) ?: adoptLegacyEntry(endpoint, clientId)

    fun write(endpoint: String, clientId: String, token: String) {
        vault.write(syncTokenVaultKey(endpoint, clientId), token)
    }

    fun delete(endpoint: String, clientId: String) {
        vault.delete(syncTokenVaultKey(endpoint, clientId))
    }

    /**
     * Up to 1.0.31 the entry was keyed by the client id alone and saved together with the database's
     * sign-in row, so it belongs to that row's server, the one callers pass. It moves to its own key
     * once; [delete] never touches it, since another server's account may still own it.
     */
    private fun adoptLegacyEntry(endpoint: String, clientId: String): String? {
        val token = vault.read(clientId) ?: return null
        write(endpoint, clientId, token)
        vault.delete(clientId)
        return token
    }
}

internal fun syncTokenVaultKey(endpoint: String, clientId: String): String {
    val server = try {
        SyncServerAddress.normalize(endpoint)
    } catch (_: IllegalArgumentException) {
        endpoint.trim().trimEnd('/')
    }
    return "kelmasync:$server:$clientId"
}
