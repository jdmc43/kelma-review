package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopCredentialVaultAcceptanceTest {
    private val required = System.getenv("KELMA_REQUIRE_DESKTOP_VAULT_ACCEPTANCE") == "true"

    @Test
    fun operatingSystemVaultRoundTrip() {
        if (!required) return
        val clientId = "desktop-test-${randomUuidString()}"
        val vault = DesktopCredentialVault()
        try {
            assertNull(vault.read(clientId))
            vault.write(clientId, "desktop-vault-test-token")
            val read = vault.read(clientId)
            assertEquals("desktop-vault-test-token", read, "read back: ${read?.take(200)?.replace("desktop-vault-test-token", "<token>")}")
        } finally {
            vault.delete(clientId)
        }
        assertNull(vault.read(clientId))
    }

    /** The same client id on two servers: two operating-system entries, and the old one moves once. */
    @Test
    fun syncTokensStaySeparatePerServer() {
        if (!required) return
        val clientId = "desktop-test-${randomUuidString()}"
        val rolling = "http://127.0.0.1:3211"
        val vault = DesktopCredentialVault()
        val tokens = SyncTokenVault(vault)
        try {
            vault.write(clientId, "production-token")
            assertEquals("production-token", tokens.read(DefaultKelmaSyncEndpoint, clientId))
            assertNull(vault.read(clientId), "the client-id-only entry moved")

            tokens.write(rolling, clientId, "rolling-token")
            assertEquals("production-token", tokens.read(DefaultKelmaSyncEndpoint, clientId))
            assertEquals("rolling-token", tokens.read(rolling, clientId))

            tokens.delete(rolling, clientId)
            tokens.delete(rolling, clientId)
            assertNull(tokens.read(rolling, clientId))
            assertEquals("production-token", tokens.read(DefaultKelmaSyncEndpoint, clientId))
        } finally {
            tokens.delete(DefaultKelmaSyncEndpoint, clientId)
            tokens.delete(rolling, clientId)
            vault.delete(clientId)
        }
        assertNull(tokens.read(DefaultKelmaSyncEndpoint, clientId))
    }
}
