package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import tech.kelma.db.KelmaDatabase

/**
 * One device vault, two account databases whose servers gave the same client id: an account on
 * Kelma's server and its copy on a test server (the rolling bridge copies accounts with their ids).
 * Signing in to the copy once overwrote the production token, and the app sent the copy's token to
 * Kelma's server.
 */
class SyncTokenServerIsolationTest {
    private val vault = InMemoryCredentialVault()
    private val drivers = mutableListOf<JdbcSqliteDriver>()
    private val production =
        StoredSyncAuth("production-token", "client", DefaultKelmaSyncEndpoint, "owner@example.org")
    private val rolling = StoredSyncAuth("rolling-token", "client", "http://127.0.0.1:3211", "owner@example.org")

    @AfterTest
    fun closeDatabases() {
        drivers.forEach(JdbcSqliteDriver::close)
    }

    @Test
    fun signingInToTheCopyLeavesTheProductionTokenAlone() {
        val productionDatabase = database()
        val rollingDatabase = database()
        store(productionDatabase).saveSignedInState(production, SyncedCollection())

        store(rollingDatabase).saveSignedInState(rolling, SyncedCollection())

        assertEquals(production, store(productionDatabase).load().auth)
        assertEquals(rolling, store(rollingDatabase).load().auth)
    }

    @Test
    fun aClientIdOnlyEntryMovesOnceToItsDatabasesServer() {
        val productionDatabase = database()
        val rollingDatabase = database()
        store(productionDatabase).saveSignedInState(production, SyncedCollection())
        store(rollingDatabase).saveSignedInState(rolling, SyncedCollection())
        // As 1.0.31 left it: one entry under the client id alone.
        vault.delete(syncTokenVaultKey(production.endpoint, "client"))
        vault.delete(syncTokenVaultKey(rolling.endpoint, "client"))
        vault.write("client", "production-token")

        assertEquals(production, store(productionDatabase).load().auth)
        assertNull(vault.read("client"))
        assertEquals(production, store(productionDatabase).load().auth, "the moved entry is read on restart")
        assertNull(store(rollingDatabase).load().auth, "the copy asks for a sign-in instead of borrowing it")
    }

    @Test
    fun signingOutOfOneServerKeepsTheOtherServersToken() {
        val productionDatabase = database()
        val rollingDatabase = database()
        store(productionDatabase).saveSignedInState(production, SyncedCollection())
        store(rollingDatabase).saveSignedInState(rolling, SyncedCollection())

        store(rollingDatabase).signOutPreservingCollection()

        assertNull(store(rollingDatabase).load().auth)
        assertEquals(production, store(productionDatabase).load().auth)

        store(productionDatabase).clearAll()
        assertNull(store(productionDatabase).load().auth)
    }

    @Test
    fun aRejectedTokenIsForgottenOnlyForItsServerAndTheAccountStays() {
        val productionDatabase = database()
        val rollingDatabase = database()
        store(productionDatabase).saveSignedInState(production, SyncedCollection())
        val copy = store(rollingDatabase)
        copy.saveSignedInState(rolling, SyncedCollection())
        copy.addLocalNote(AddNoteDraft("Default", "front", "back"), nowMillis = 1_000L, noteGuid = "unsynced-note")

        copy.forgetSyncToken()

        assertNull(copy.load().auth)
        assertNotNull(KelmaDatabase(rollingDatabase).kelmaQueries.selectAuth().executeAsOneOrNull())
        assertEquals(production, store(productionDatabase).load().auth)

        copy.saveSignedInState(rolling.copy(token = "new-rolling-token"), SyncedCollection())
        assertEquals("new-rolling-token", copy.load().auth?.token)
        assertEquals(setOf("unsynced-note"), copy.loadLocalContent().notes.keys, "signing in again keeps local work")
    }

    private fun database(): JdbcSqliteDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also {
        KelmaDatabase.Schema.create(it)
        drivers += it
    }

    private fun store(driver: JdbcSqliteDriver) =
        PersistentCollectionStore(KelmaDatabase(driver), credentialVault = vault)
}
