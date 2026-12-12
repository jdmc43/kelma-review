package tech.kelma.app

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import tech.kelma.app.PluginCapability.Accounts
import tech.kelma.app.PluginCapability.NotesRead
import tech.kelma.app.PluginCapability.NotesWrite
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.plugin.KelmaAccount
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exporting, importing and deleting media, and the accounts and syncing (plugin API, part B3). */
class PluginExchangeApiTest {
    private val fixture = AssistantFixture()
    private val collection = PluginCollectionBridge(fixture.collection, setOf(NotesRead, NotesWrite))

    private fun assertKind(kind: Kind, call: () -> Unit) =
        assertEquals(kind, assertFailsWith<KelmaPluginException> { call() }.kind)

    @Test
    fun aDeckGoesOutAsAnAnkiPackageAndComesInAsImportDoesIt() {
        val apkg = collection.exportPackage("german", withScheduling = false, withMedia = true)
        assertEquals("PK", String(apkg.copyOfRange(0, 2)), "a zip, as .apkg is")
        assertKind(Kind.NotFound) { collection.exportPackage("Nowhere", withScheduling = false, withMedia = false) }

        val elsewhere = AssistantFixture(downloaded = SyncedCollection())
        val imported = PluginCollectionBridge(elsewhere.collection, setOf(NotesRead, NotesWrite))
            .importFile("German.apkg", apkg)
        assertEquals(1, imported.notes)
        assertEquals(2, imported.cards)
        val notes = elsewhere.collection.let { runBlocking { it.snapshot() } }.collection.notes.values
        assertEquals(listOf("Hund"), notes.map { it.fields.first() })
    }

    @Test
    fun onlyMediaAddedHereAndUnusedCanBeDeleted() {
        val name = collection.storeMedia("bell.mp3", byteArrayOf(1, 2, 3))
        collection.deleteMedia(name)
        assertFalse(name in collection.mediaNames())
        collection.deleteMedia("never-was.mp3")

        val used = collection.storeMedia("dog.jpg", byteArrayOf(4, 5, 6))
        collection.updateNote("note-hund", mapOf("Meaning" to "dog <img src=\"$used\">"), null)
        assertEquals(
            "A note still uses $used",
            assertFailsWith<KelmaPluginException> { collection.deleteMedia(used) }.message,
        )
    }

    @Test
    fun accountsAreTheAppsAndSyncWaitsForItsResult() {
        val ui = PluginUi()
        val accounts = PluginAccountsBridge(ui, setOf(Accounts))
        val mika = LocalAccountChoice("mika@example.org", "https://kelma.tech")
        ui.shown.value = PluginShown(accounts = listOf(mika), activeAccount = mika)
        assertEquals(listOf(KelmaAccount("mika@example.org", "https://kelma.tech")), accounts.list())
        assertEquals(KelmaAccount("mika@example.org", "https://kelma.tech"), accounts.active())
        assertFalse(accounts.switchTo(KelmaAccount("sam@example.org", "https://kelma.tech")))

        val requests = mutableListOf<PluginRequest>()
        val failures = mutableListOf<String?>()
        runBlocking {
            val collecting = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
                ui.requests.collect { request ->
                    requests += request
                    if (request is PluginRequest.Sync) request.done.complete(failures.removeFirstOrNull())
                }
            }
            assertTrue(accounts.switchTo(KelmaAccount("mika@example.org", "https://kelma.tech")))
            accounts.sync()
            failures += "KelmaSync can't be reached"
            assertEquals(
                "KelmaSync can't be reached",
                assertFailsWith<KelmaPluginException> { accounts.sync() }.message,
            )
            collecting.cancel()
        }
        assertEquals(PluginRequest.SwitchAccount(mika), requests.first())
        assertEquals(3, requests.size)
        assertKind(Kind.NotAllowed) { PluginAccountsBridge(ui, setOf(NotesRead)).list() }
        assertNull(PluginAccountsBridge(PluginUi(), setOf(Accounts)).active())
    }
}
