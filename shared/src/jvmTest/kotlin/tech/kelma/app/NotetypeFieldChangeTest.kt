package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tech.kelma.db.KelmaDatabase

/** Adding, deleting and reordering fields rewrites the type's notes, and they never reach KelmaSync first. */
class NotetypeFieldChangeTest {
    private fun storeWithLocalNote(): PersistentCollectionStore = newStore().apply {
        replaceCollection(downloaded(), nowMillis = 1_000L)
        contentEditor.addNotes(
            listOf(NewNoteDraft(VocabTypeId, "German", listOf("Katze", "cat", "die"))),
            nowMillis = 1_500L,
            newGuid = { "local-katze" },
        )
    }

    private fun PersistentCollectionStore.saveDraft(nowMillis: Long = 2_000L, edit: (NotetypeDraft) -> NotetypeDraft) {
        val displayed = load().let { it.collection.withLocalContent(it.localContent) }
        val draft = edit(NotetypeDraft.of(displayed.notetypes.getValue(VocabTypeId)))
        contentEditor.saveNotetype(draft.toNotetype { 99L }, nowMillis, NotetypeFieldMap(draft.baseFieldCount, draft.fieldMap))
    }

    private fun PersistentCollectionStore.fields(guid: String): List<String> =
        load().let { it.collection.withLocalContent(it.localContent) }.notes.getValue(guid).fields

    @Test
    fun movingFieldsRewritesEveryNoteOfTheType() {
        val store = storeWithLocalNote()
        store.saveDraft { it.moveField(2, 0).addField("Example") }

        assertEquals(listOf("der", "Hund", "dog", ""), store.fields("note-hund"))
        assertEquals(listOf("die", "Katze", "cat", ""), store.fields("local-katze"))
        val edit = store.loadLocalContent().notetypeEdits.getValue(VocabTypeId)
        assertEquals(listOf("Article", "Word", "Meaning", "Example"), NotetypeDraft.of(edit).fields.map { it.name })
        // A later save that moves nothing keeps the stored map; a rename moves nothing either.
        store.saveDraft(nowMillis = 3_000L) { it.renameField(3, "Sentence") }
        assertEquals(listOf("der", "Hund", "dog", ""), store.fields("note-hund"))
        assertEquals(setOf(VocabTypeId), store.prepareSyncUpload().notetypesHoldingNotes)
    }

    @Test
    fun notesWaitUntilKelmaSyncHasTheNoteType() {
        val store = storeWithLocalNote()
        store.saveDraft { it.moveField(1, 0) }
        val plan = store.prepareSyncUpload()
        assertEquals(setOf(VocabTypeId), plan.notetypesHoldingNotes)
        assertEquals(setOf("note-hund", "local-katze"), plan.notes.map { it.guid }.toSet())

        store.applySyncPushResult(SyncPushResult(uploadedNotetypeEdits = plan.notetypeEdits))
        assertTrue(store.prepareSyncUpload().notetypesHoldingNotes.isEmpty(), "accepted: notes may go")
    }

    @Test
    fun templateOnlyEditsHoldNothingBack() {
        val store = storeWithLocalNote()
        store.saveDraft { it.withCss(".card { color: teal; }").renameField(0, "Wort") }
        assertTrue(store.prepareSyncUpload().notetypesHoldingNotes.isEmpty())
        assertEquals(listOf("Hund", "dog", "der"), store.fields("note-hund"))
    }

    @Test
    fun discardingTheNoteTypeBringsTheNotesBack() {
        val store = storeWithLocalNote()
        store.saveDraft { it.deleteField(1).addField("Example") }
        assertEquals(listOf("Hund", "der", ""), store.fields("note-hund"))
        store.updateNoteFields("note-hund", listOf("Hund!", "der", "Der Hund bellt."), listOf("animal"))

        store.applySyncPushResult(
            SyncPushResult(conflicts = listOf(SyncUploadConflict(NotetypeConflictKind, "$VocabTypeId", "{\"name\":\"Vocab\"}"))),
        )
        store.resolveSyncConflict(store.loadSyncConflicts().single(), keepLocal = false)

        assertEquals(listOf("Hund!", "dog", "der"), store.fields("note-hund"), "deleted field comes back from KelmaSync")
        assertEquals(listOf("Katze", "", "die"), store.fields("local-katze"), "a note KelmaSync never had stays empty there")
        assertTrue(store.loadLocalContent().notetypeEdits.isEmpty())
        assertNull(store.loadSyncConflicts().firstOrNull())
    }

    @Test
    fun migration42AddsTheFieldMapColumn() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        driver.execute(null, "DROP TABLE local_notetype_edits", 0)
        driver.execute(
            null,
            """CREATE TABLE local_notetype_edits (notetype_id INTEGER NOT NULL PRIMARY KEY, name TEXT NOT NULL,
               definition_json TEXT NOT NULL, base_checksum TEXT NOT NULL, client_modified_at_ms INTEGER NOT NULL,
               upload_state TEXT NOT NULL DEFAULT 'pending', force_override INTEGER NOT NULL DEFAULT 0, conflict_json TEXT)""",
            0,
        )
        driver.execute(null, "INSERT INTO local_notetype_edits VALUES (1, 'Old', '{}', 'c', 5, 'pending', 0, NULL)", 0)
        KelmaDatabase.Schema.migrate(driver, 42, 43)
        val row = KelmaDatabase(driver).kelmaQueries.selectLocalNotetypeEdits().executeAsList().single()
        assertEquals("Old", row.name)
        assertNull(row.field_map_json)
    }
}
