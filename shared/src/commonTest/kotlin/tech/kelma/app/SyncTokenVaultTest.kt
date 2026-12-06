package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class SyncTokenVaultTest {
    private val production = DefaultKelmaSyncEndpoint
    private val rolling = "http://127.0.0.1:3211"

    @Test
    fun theSameClientOnTwoServersKeepsTwoTokens() {
        val tokens = SyncTokenVault(InMemoryCredentialVault())

        tokens.write(production, "client", "production-token")
        tokens.write(rolling, "client", "rolling-token")

        assertEquals("production-token", tokens.read(production, "client"))
        assertEquals("rolling-token", tokens.read(rolling, "client"))
    }

    @Test
    fun deletingOneServersTokenKeepsTheOther() {
        val tokens = SyncTokenVault(InMemoryCredentialVault())
        tokens.write(production, "client", "production-token")
        tokens.write(rolling, "client", "rolling-token")

        tokens.delete(rolling, "client")

        assertNull(tokens.read(rolling, "client"))
        assertEquals("production-token", tokens.read(production, "client"))
    }

    @Test
    fun aClientIdOnlyEntryMovesOnceToTheServerThatReadsIt() {
        val vault = InMemoryCredentialVault()
        vault.write("client", "legacy-token")
        val tokens = SyncTokenVault(vault)

        assertEquals("legacy-token", tokens.read(production, "client"))

        assertNull(vault.read("client"), "the client-id-only entry is gone")
        assertEquals("legacy-token", vault.read(syncTokenVaultKey(production, "client")))
        assertNull(tokens.read(rolling, "client"), "another server never falls back to it")
    }

    @Test
    fun deleteNeverRemovesAClientIdOnlyEntry() {
        val vault = InMemoryCredentialVault()
        vault.write("client", "legacy-token")

        SyncTokenVault(vault).delete(rolling, "client")

        assertEquals("legacy-token", vault.read("client"))
    }

    @Test
    fun keysUseTheCanonicalServerAddress() {
        val key = syncTokenVaultKey(production, "client")

        assertEquals("kelmasync:https://sync2.kelma.tech:client", key)
        assertEquals(key, syncTokenVaultKey("https://SYNC2.kelma.tech/", "client"))
        assertEquals(key, syncTokenVaultKey("https://sync2.ankiai.tech", "client"), "the server's former name")
        assertNotEquals(key, syncTokenVaultKey(rolling, "client"))
        assertNotEquals(key, syncTokenVaultKey(production, "other-client"))
    }
}
