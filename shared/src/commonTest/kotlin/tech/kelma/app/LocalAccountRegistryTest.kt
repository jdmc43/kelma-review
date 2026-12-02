package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class LocalAccountRegistryTest {
    @Test
    fun theColorSchemeIsKeptOnThisDeviceAcrossAccounts() {
        val storage = MemoryAccountRegistryStorage()
        val registry = LocalAccountRegistry(storage)
        assertEquals(KelmaColorScheme.Classic, registry.colorScheme())

        registry.setColorScheme(KelmaColorScheme.Olive)
        registry.activate("https://sync2.kelma.tech", "alice")
        registry.deactivate()
        registry.remove("https://sync2.kelma.tech", "alice")

        assertEquals(KelmaColorScheme.Olive, LocalAccountRegistry(storage).colorScheme())
    }

    @Test
    fun theReviewRoundTimerIsOnByDefaultAndTurningItOffIsKept() {
        val storage = MemoryAccountRegistryStorage()
        assertEquals(true, LocalAccountRegistry(storage).showReviewRoundTimer())

        LocalAccountRegistry(storage).setShowReviewRoundTimer(false)
        assertEquals(false, LocalAccountRegistry(storage).showReviewRoundTimer())

        LocalAccountRegistry(storage).setShowReviewRoundTimer(true)
        assertEquals(true, LocalAccountRegistry(storage).showReviewRoundTimer())
    }

    @Test
    fun theFinishedCountIsOnByDefaultAndTurningItOffIsKept() {
        val storage = MemoryAccountRegistryStorage()
        assertEquals(true, LocalAccountRegistry(storage).showReviewFinishedCount())

        LocalAccountRegistry(storage).setShowReviewFinishedCount(false)
        assertEquals(false, LocalAccountRegistry(storage).showReviewFinishedCount())

        LocalAccountRegistry(storage).setShowReviewFinishedCount(true)
        assertEquals(true, LocalAccountRegistry(storage).showReviewFinishedCount())
    }

    @Test
    fun accountsKeepStableCollectionDatabasesAcrossSignOutAndSwitching() {
        val storage = MemoryAccountRegistryStorage()
        val registry = LocalAccountRegistry(storage)

        assertEquals(LegacyCollectionDatabaseName, registry.activeDatabaseName())
        val first = registry.activate("https://sync2.kelma.tech", "alice")
        registry.deactivate()
        assertEquals(GuestCollectionDatabaseName, registry.activeDatabaseName())
        val second = registry.activate("https://sync2.kelma.tech", "bob")
        assertNotEquals(first, second)
        assertEquals(first, registry.activate("https://sync2.kelma.tech/", "ALICE"))

        val restored = LocalAccountRegistry(storage)
        assertEquals(first, restored.activeDatabaseName())
        assertEquals(2, restored.accounts().size)
    }

    @Test
    fun removingAnAccountDropsItsRegistryEntryAndDeactivatesIt() {
        val storage = MemoryAccountRegistryStorage()
        val registry = LocalAccountRegistry(storage)
        val aliceDatabase = registry.activate("https://sync2.kelma.tech", "alice@example.com")
        registry.activate("https://sync2.kelma.tech", "bob@example.com")
        registry.activate("https://sync2.kelma.tech", "alice@example.com")

        val removed = registry.remove("https://sync2.kelma.tech/", "ALICE@example.com")

        assertEquals(aliceDatabase, removed?.databaseName)
        assertNull(registry.activeAccount())
        assertNull(registry.databaseName("https://sync2.kelma.tech", "alice@example.com"))
        assertEquals(listOf("bob@example.com"), registry.accounts().map(LocalAccountRecord::username))
        assertEquals(GuestCollectionDatabaseName, LocalAccountRegistry(storage).activeDatabaseName())
    }

    @Test
    fun legacyCollectionCanBeRegisteredWithoutMovingItsDatabase() {
        val storage = MemoryAccountRegistryStorage()
        val registry = LocalAccountRegistry(storage)

        registry.registerCurrent(
            "https://sync2.kelma.tech",
            "legacy-user",
            LegacyCollectionDatabaseName,
        )
        registry.deactivate()

        assertEquals(
            LegacyCollectionDatabaseName,
            registry.activate("https://sync2.kelma.tech", "legacy-user"),
        )
    }
}

private class MemoryAccountRegistryStorage : LocalAccountRegistryStorage {
    private var value: String? = null

    override fun read(): String? = value

    override fun write(value: String) {
        this.value = value
    }
}
