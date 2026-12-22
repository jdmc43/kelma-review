package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.runBlocking
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Links made on this device reach KelmaSync, come back from it, and follow other devices (runSyncCycle). */
class CardLinkStoreSyncTest {
    private val base = SyncCard(1, "base", "Deck")
    private val built = SyncCard(2, "built", "Deck")
    private val link = CardLink(base.cardKey, built.cardKey)

    @Test
    fun aLinkSyncsBothWaysAndAnotherDevicesRemovalWins() = runBlocking {
        withSignedInStore { store ->
            val server = LinkServer(collection())
            store.setCardLinks(listOf(link), linked = true, nowMillis = 1_000)
            assertEquals(setOf(link), store.loadLocalContent().cardLinks)

            val cycle = runSyncCycle(server, store, "token", store.load().collection)

            assertEquals(1, server.rows.size)
            assertTrue(server.rows.values.single().linked)
            assertEquals(1, cycle.pushed.uploadedCardLinkIntentIds.size)
            assertEquals(setOf(link), cycle.localContent.cardLinks)
            assertTrue(store.prepareSyncUpload().cardLinks.isEmpty(), "KelmaSync shows the link: nothing left to send")

            server.removeFromAnotherDevice(link, atMillis = 9_000_000_000_000)
            val after = runSyncCycle(server, store, "token", store.load().collection)
            assertTrue(after.localContent.cardLinks.isEmpty())
            assertEquals(listOf("", "t1", "t2"), server.askedCursors)
        }
    }

    @Test
    fun aLinkKelmaSyncRefusesIsDroppedWithANotice() = runBlocking {
        withSignedInStore { store ->
            val server = LinkServer(collection(), refuse = true)
            store.setCardLinks(listOf(link), linked = true, nowMillis = 1_000)
            val messages = mutableListOf<String>()

            val cycle = runSyncCycle(
                server, store, "token", store.load().collection,
                onProgress = { messages += it.message },
            )

            assertTrue(cycle.localContent.cardLinks.isEmpty())
            assertTrue(store.prepareSyncUpload().cardLinks.isEmpty())
            assertTrue(messages.any { "wasn't saved" in it && "loop" in it }, messages.toString())
        }
    }

    @Test
    fun linksAreNotSentToAServerWithoutThem() = runBlocking {
        withSignedInStore(capabilities = emptySet()) { store ->
            store.setCardLinks(listOf(link), linked = true, nowMillis = 1_000)
            assertTrue(store.prepareSyncUpload().cardLinks.isEmpty())
            assertEquals(setOf(link), store.loadLocalContent().cardLinks, "the link still works on this device")
        }
    }

    /** A learning path's link waits for a server that knows its kind, keeps the kind, and yields to a plain link. */
    @Test
    fun linksUntilLearned() = runBlocking {
        val learning = link.copy(untilLearned = true)
        withSignedInStore { store ->
            store.setCardLinks(listOf(learning), linked = true, nowMillis = 1_000)
            assertTrue(store.prepareSyncUpload().cardLinks.isEmpty(), "an older server would refuse the field")
        }
        withSignedInStore(setOf(CardLinksSyncCapability, CardLinksUntilLearnedCapability)) { store ->
            store.setCardLinks(listOf(learning), linked = true, nowMillis = 1_000)
            assertTrue(store.loadLocalContent().cardLinks.single().untilLearned)
            assertTrue(store.prepareSyncUpload().cardLinks.single().body.untilLearned)
            store.setCardLinks(listOf(link), linked = true, nowMillis = 2_000)
            assertEquals(false, store.loadLocalContent().cardLinks.single().untilLearned, "made by hand: a plain link")
            store.setCardLinks(listOf(learning), linked = true, nowMillis = 3_000)
            assertEquals(false, store.loadLocalContent().cardLinks.single().untilLearned, "a path leaves it plain")
        }
    }

    private fun collection(capabilities: Set<String> = setOf(CardLinksSyncCapability)) = SyncedCollection(
        notes = mapOf(
            "base" to SyncNote("base", fields = listOf("Base", "b")),
            "built" to SyncNote("built", fields = listOf("Built", "b")),
        ),
        cards = mapOf(1L to base, 2L to built),
        deckNames = setOf("Deck"),
        serverTime = "t0",
        capabilities = capabilities,
    )

    private suspend fun withSignedInStore(
        capabilities: Set<String> = setOf(CardLinksSyncCapability),
        block: suspend (PersistentCollectionStore) -> Unit,
    ) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        store.saveSignedInState(
            StoredSyncAuth("token", "client", "https://links.kelma.invalid", "links@example.com"),
            collection(capabilities),
            1_000,
        )
        try {
            block(store)
        } finally {
            driver.close()
        }
    }
}

/** Keeps link rows like KelmaSync: newest client time wins; can refuse every link (as for a loop). */
private class LinkServer(private val collection: SyncedCollection, private val refuse: Boolean = false) :
    KelmaSyncService {
    val rows = mutableMapOf<CardLink, SyncCardLink>()
    val askedCursors = mutableListOf<String>()
    private var version = 0

    override suspend fun login(username: String, password: String) = LoginResponse("token", "client")

    override suspend fun pull(token: String, current: SyncedCollection): PullReport {
        askedCursors += current.cardLinksCursor.orEmpty()
        version++
        return PullReport(
            collection.copy(serverTime = "t$version", cardLinksCursor = "t$version"),
            downloaded = 0,
            removed = 0,
            cardLinks = rows.values.toList(),
        )
    }

    override suspend fun push(token: String, plan: SyncUploadPlan): SyncPushResult {
        if (refuse) {
            return SyncPushResult(refusedCardLinks = plan.cardLinks.map { RefusedCardLink(it.intentId, "cycle") })
        }
        plan.cardLinks.forEach { pending ->
            val body = pending.body
            rows[pending.link] = SyncCardLink(
                body.prerequisiteNoteGuid, body.prerequisiteOrd, body.dependentNoteGuid, body.dependentOrd,
                body.linked, body.intentId, body.clientModifiedAt, body.clientModifiedAt, body.untilLearned,
            )
        }
        return SyncPushResult(uploadedCardLinkIntentIds = plan.cardLinks.mapTo(mutableSetOf()) { it.intentId })
    }

    fun removeFromAnotherDevice(link: CardLink, atMillis: Long) {
        rows[link] = SyncCardLink(
            link.prerequisite.noteGuid, link.prerequisite.ord, link.dependent.noteGuid, link.dependent.ord,
            false, "99999999-9999-4999-8999-999999999999",
            epochMillisToRfc3339(atMillis), epochMillisToRfc3339(atMillis),
        )
    }
}
