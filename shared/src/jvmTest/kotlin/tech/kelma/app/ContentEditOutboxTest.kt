package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import tech.kelma.db.KelmaDatabase
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContentEditOutboxTest {
    @Test
    fun batchNotesUseEveryFieldAndGenerateOnlyFilledTemplates() {
        val store = newStore()
        store.replaceCollection(downloaded(), nowMillis = 1_000L)
        var next = 0
        val created = store.contentEditor.addNotes(
            listOf(
                NewNoteDraft(VocabTypeId, "German::Nouns", listOf("Hund", "dog", ""), listOf("animal")),
                NewNoteDraft(VocabTypeId, "German::Nouns", listOf("Katze", "cat", "die"), emptyList()),
            ),
            nowMillis = 2_000L,
            newGuid = { "local-test-${next++}" },
        )

        assertEquals(listOf(listOf(0), listOf(0, 1)), created.map { note -> note.cardIds.map { ordOf(store, it) } })
        val local = store.loadLocalContent()
        assertEquals(listOf("Katze", "cat", "die"), local.notes.getValue("local-test-1").fields)
        assertTrue("German::Nouns" in local.deckNames)
        val plan = store.prepareSyncUpload()
        assertEquals(setOf("local-test-0", "local-test-1"), plan.notes.map { it.guid }.toSet())
        assertEquals(3, plan.notes.sumOf { it.cards.size })
    }

    @Test
    fun batchNotesAreAllOrNothingAndValidateClozeDeletions() {
        val store = newStore()
        store.replaceCollection(downloaded(), nowMillis = 1_000L)
        assertFailsWith<IllegalArgumentException> {
            store.contentEditor.addNotes(
                listOf(
                    NewNoteDraft(VocabTypeId, "German", listOf("ok", "fine", "")),
                    NewNoteDraft(VocabTypeId, "German", listOf("too", "few")),
                ),
            )
        }
        assertTrue(store.loadLocalContent().notes.isEmpty())
        val failure = assertFailsWith<IllegalArgumentException> {
            store.contentEditor.addNotes(listOf(NewNoteDraft(ClozeTypeId, "German", listOf("no deletion", ""))))
        }
        assertTrue("{{c1::" in failure.message.orEmpty())
        val cloze = store.contentEditor.addNotes(
            listOf(NewNoteDraft(ClozeTypeId, "German", listOf("{{c1::Der}} {{c3::Hund}}", ""))),
            newGuid = { "local-cloze" },
        )
        assertEquals(listOf(0, 2), cloze.single().cardIds.map { ordOf(store, it) })
    }

    @Test
    fun cardMoveOverlaysUploadsKeepingSchedulingAndClearsAfterConfirmingPull() {
        val directory = Files.createTempDirectory("kelma-moves")
        val path = directory.resolve("kelma.db")
        val first = fileStore(path)
        first.replaceCollection(downloaded(), nowMillis = 1_000L)
        val card = first.load().collection.cards.getValue(11L)
        first.contentEditor.moveCards(listOf(card), "German::Archive", nowMillis = 3_000L)

        val reopened = fileStore(path)
        val state = reopened.load()
        val displayed = state.collection.withLocalContent(state.localContent)
        assertEquals("German::Archive", displayed.cards.getValue(11L).deckName)
        assertEquals("German", displayed.cards.getValue(12L).deckName)
        val move = reopened.prepareSyncUpload().cardMoves.single()
        assertEquals("German::Archive", move.body.deckName)
        assertEquals(card.scheduling, move.body.scheduling)
        assertEquals("German::Archive", move.deck?.first)

        reopened.applySyncPushResult(SyncPushResult(uploadedCardMoves = listOf(move)))
        assertTrue(reopened.prepareSyncUpload().cardMoves.isEmpty())
        val confirmed = downloaded().let { collection ->
            collection.copy(cards = collection.cards + (11L to card.copy(deckName = "German::Archive")))
        }
        reopened.replaceCollection(confirmed, nowMillis = 4_000L)
        assertTrue(reopened.loadLocalContent().cardMoves.isEmpty())
        directory.toFile().deleteRecursively()
    }

    @Test
    fun uploadedMoveRetriesUntilKelmaSyncShowsItAndFollowsDeckRenames() {
        val store = newStore()
        store.replaceCollection(downloaded(), nowMillis = 1_000L)
        val card = store.load().collection.cards.getValue(11L)
        store.contentEditor.moveCards(listOf(card), "Later", nowMillis = 2_000L)
        store.renameLocalDeck("Later", "Someday", nowMillis = 2_500L)
        val move = store.prepareSyncUpload().cardMoves.single()
        assertEquals("Someday", move.body.deckName)

        store.applySyncPushResult(SyncPushResult(uploadedCardMoves = listOf(move)))
        store.replaceCollection(downloaded(), nowMillis = 3_000L)
        assertEquals("Someday", store.prepareSyncUpload().cardMoves.single().body.deckName)
    }

    @Test
    fun movingALocallyAuthoredCardChangesItInPlace() {
        val store = newStore()
        store.replaceCollection(downloaded(), nowMillis = 1_000L)
        val created = store.contentEditor.addNotes(
            listOf(NewNoteDraft(VocabTypeId, "German", listOf("Baum", "tree", ""))),
            newGuid = { "local-tree" },
        )
        val localCard = store.loadLocalContent().cards.getValue(created.single().cardIds.single())
        store.contentEditor.moveCards(listOf(localCard), "Plants")
        val content = store.loadLocalContent()
        assertEquals("Plants", content.cards.getValue(localCard.cardId).deckName)
        assertTrue(content.cardMoves.isEmpty())
        assertEquals("Plants", store.prepareSyncUpload().notes.single().cards.single().second.deckName)
    }

    @Test
    fun notetypeEditOverlaysUploadsWithBaseChecksumAndResolvesConflicts() {
        val store = newStore()
        store.replaceCollection(downloaded(), nowMillis = 1_000L)
        val original = store.load().collection.notetypes.getValue(VocabTypeId)
        val edited = original.copy(definition = original.definition.withCss(".card { color: blue; }"))
        store.contentEditor.saveNotetype(edited, nowMillis = 2_000L)

        val state = store.load()
        val displayed = state.collection.withLocalContent(state.localContent)
        assertEquals(".card { color: blue; }", displayed.notetypes.getValue(VocabTypeId).definition.css())
        val upload = store.prepareSyncUpload().notetypeEdits.single()
        assertEquals("vocab-v1", upload.body.baseChecksum)
        assertEquals(false, upload.forceOverride)

        store.applySyncPushResult(
            SyncPushResult(conflicts = listOf(SyncUploadConflict(NotetypeConflictKind, "$VocabTypeId", "{}"))),
        )
        assertTrue(store.prepareSyncUpload().notetypeEdits.isEmpty())
        val conflict = store.loadSyncConflicts().single()
        assertEquals(NotetypeConflictKind, conflict.kind)
        store.resolveSyncConflict(conflict, keepLocal = true)
        val forced = store.prepareSyncUpload().notetypeEdits.single()
        assertTrue(forced.forceOverride)

        store.applySyncPushResult(SyncPushResult(uploadedNotetypeEdits = listOf(forced)))
        val confirmed = downloaded().let { collection ->
            collection.copy(notetypes = collection.notetypes + (VocabTypeId to edited.copy(checksum = "vocab-v2")))
        }
        store.replaceCollection(confirmed, nowMillis = 3_000L)
        assertTrue(store.loadLocalContent().notetypeEdits.isEmpty())
    }

    @Test
    fun discardingANotetypeConflictRestoresTheServerVersion() {
        val store = newStore()
        store.replaceCollection(downloaded(), nowMillis = 1_000L)
        val original = store.load().collection.notetypes.getValue(VocabTypeId)
        store.contentEditor.saveNotetype(original.copy(definition = original.definition.withCss("x")))
        store.applySyncPushResult(
            SyncPushResult(conflicts = listOf(SyncUploadConflict(NotetypeConflictKind, "$VocabTypeId", "{}"))),
        )
        store.resolveSyncConflict(store.loadSyncConflicts().single(), keepLocal = false)
        assertTrue(store.loadLocalContent().notetypeEdits.isEmpty())
        assertNull(store.loadSyncConflicts().firstOrNull())
    }

    @Test
    fun migration39AddsTheContentEditOutboxes() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        driver.execute(null, "DROP TABLE local_card_moves", 0)
        driver.execute(null, "DROP TABLE local_notetype_edits", 0)
        KelmaDatabase.Schema.migrate(driver, 39, 40)
        val queries = KelmaDatabase(driver).kelmaQueries
        queries.upsertLocalCardMove("n", 0L, 1L, "Deck", 5L)
        assertEquals("Deck", queries.selectLocalCardMoves().executeAsList().single().deck_name)
        assertEquals(0L, queries.countUploadedContentEdits().executeAsOne())
    }

    private fun ordOf(store: PersistentCollectionStore, cardId: Long): Int =
        store.loadLocalContent().cards.getValue(cardId).ord
}

internal const val VocabTypeId = 1_700_000_000_001L
internal const val ClozeTypeId = 1_700_000_000_002L

/** Vocabulary type: Word/Meaning/Article; card 2 only when Article is filled. Plus a cloze type. */
internal fun downloaded(): SyncedCollection {
    val vocab = SyncNotetype(
        VocabTypeId,
        "Vocab",
        definition(
            listOf("Word", "Meaning", "Article"),
            listOf(
                "Recognise" to "{{Word}}",
                "Article" to "{{#Article}}{{Word}}: der, die or das?{{/Article}}",
            ),
        ),
        checksum = "vocab-v1",
    )
    val cloze = SyncNotetype(
        ClozeTypeId,
        "Cloze",
        definition(listOf("Text", "Extra"), listOf("Cloze" to "{{cloze:Text}}")),
        checksum = "cloze-v1",
    )
    val note = SyncNote("note-hund", VocabTypeId, listOf("Hund", "dog", "der"), checksum = "n1")
    return SyncedCollection(
        notes = mapOf(note.guid to note),
        cards = mapOf(
            11L to SyncCard(11L, note.guid, "German", 0, scheduling = buildJsonObject { put("ivl", 9) }),
            12L to SyncCard(12L, note.guid, "German", 1),
        ),
        notetypes = mapOf(VocabTypeId to vocab, ClozeTypeId to cloze),
        deckRecords = mapOf("German" to SyncDeck("German", checksum = "d1")),
        deckNames = setOf("German"),
        serverTime = "t1",
    )
}

private fun definition(fields: List<String>, templates: List<Pair<String, String>>): JsonObject = buildJsonObject {
    putJsonArray("flds") { fields.forEach { addJsonObject { put("name", it) } } }
    putJsonArray("tmpls") {
        templates.forEachIndexed { index, (name, qfmt) ->
            addJsonObject {
                put("name", name)
                put("ord", index)
                put("qfmt", qfmt)
                put("afmt", "{{FrontSide}}<hr id=answer>{{Meaning}}")
            }
        }
    }
    put("css", ".card {}")
}

internal fun JsonObject.withCss(css: String): JsonObject = JsonObject(this + ("css" to JsonPrimitive(css)))

internal fun JsonObject.css(): String = (this["css"] as? JsonPrimitive)?.content.orEmpty()

internal fun newStore(): PersistentCollectionStore {
    val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    KelmaDatabase.Schema.create(driver)
    return PersistentCollectionStore(KelmaDatabase(driver))
}

private fun fileStore(path: java.nio.file.Path): PersistentCollectionStore =
    PersistentCollectionStore(KelmaDatabase(openDesktopDatabase(path.toFile())))
