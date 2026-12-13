package tech.kelma.app

import kotlinx.datetime.LocalDate
import tech.kelma.app.PluginCapability.NotesRead
import tech.kelma.app.PluginCapability.NotesWrite
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.plugin.KelmaNewNote
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A plugin's Undo: its own changes newest first, answers from the collection's history, and the study day. */
class PluginUndoTest {
    private val fixture = AssistantFixture()
    private val collection = PluginCollectionBridge(
        fixture.collection,
        setOf(NotesRead, NotesWrite),
        startedAtMillis = AssistantFixture.Now - 1,
    )

    @Test
    fun aPluginsChangesAreUndoneNewestFirst() {
        collection.updateNote("note-hund", mapOf("Meaning" to "hound"), null)
        collection.addTags(listOf("note-hund"), listOf("pets"))
        collection.moveCards(listOf(11L), "German::Archive")
        collection.setFlag(listOf(11L), 3)
        collection.setSuspended(listOf(12L), true)

        assertEquals("Suspend cards", collection.undo())
        assertEquals(false, collection.cards(listOf(12L)).single().suspended)
        assertEquals("Flag cards", collection.undo())
        assertEquals(0, collection.cards(listOf(11L)).single().flag)
        assertEquals("Move cards", collection.undo())
        assertEquals("German", collection.cards(listOf(11L)).single().deck)
        assertEquals("Add tags", collection.undo())
        assertEquals(emptyList(), collection.notes(listOf("note-hund")).single().tags)
        assertEquals("Edit note", collection.undo())
        assertEquals("dog", collection.notes(listOf("note-hund")).single().fields["Meaning"])
        assertNull(collection.undo())
    }

    @Test
    fun addedNotesAreDeletedAndAnAnswerIsTakenBack() {
        val note = KelmaNewNote("German", VocabTypeId, mapOf("Word" to "Katze", "Meaning" to "cat"))
        val added = collection.addNotes(listOf(note)).single()
        assertEquals("Add notes", collection.undo())
        assertEquals(emptyList(), collection.notes(listOf(added.guid)))

        collection.answer(11L, 3, 1_000L)
        assertEquals(1, collection.reviews(listOf(11L)).size)
        assertEquals("Answer", collection.undo())
        assertEquals(emptyList(), collection.reviews(listOf(11L)))
        assertNull(collection.undo())
    }

    @Test
    fun aChangeUndoCantTakeBackEndsWhatItCanReach() {
        collection.updateNote("note-hund", mapOf("Meaning" to "hound"), null)
        collection.setDueDate(listOf(12L), 2)
        assertNull(collection.undo(), "a due date can't be undone, so nothing before it can be either")
        assertEquals("hound", collection.notes(listOf("note-hund")).single().fields["Meaning"])
    }

    @Test
    fun theStudyDayIsTheLearnersDay() {
        val day = collection.studyDay()
        val policy = fixture.snapshot().studyDayPolicy
        assertEquals(LocalDate.fromEpochDays(studyDayAt(AssistantFixture.Now, policy).toInt()).toString(), day.date)
        assertTrue(AssistantFixture.Now in day.startedAtMillis until day.nextDayAtMillis)
    }
}
