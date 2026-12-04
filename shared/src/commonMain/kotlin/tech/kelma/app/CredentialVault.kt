package tech.kelma.app

import androidx.compose.runtime.Composable

/**
 * Stores secrets outside the collection database, each under its own key: the operating system's
 * credential store on desktop (macOS Keychain, Windows Credential Manager, Linux Secret Service),
 * the iOS Keychain, and preferences encrypted with an Android Keystore key. Sync tokens use
 * [SyncTokenVault]'s keys.
 */
interface CredentialVault {
    fun read(key: String): String?
    fun write(key: String, token: String)
    fun delete(key: String)
}

class InMemoryCredentialVault : CredentialVault {
    private val tokens = mutableMapOf<String, String>()

    override fun read(key: String): String? = tokens[key]

    override fun write(key: String, token: String) {
        require(token.isNotBlank()) { "Authentication token cannot be blank" }
        tokens[key] = token
    }

    override fun delete(key: String) {
        tokens.remove(key)
    }
}

@Composable
expect fun rememberCredentialVault(): CredentialVault
