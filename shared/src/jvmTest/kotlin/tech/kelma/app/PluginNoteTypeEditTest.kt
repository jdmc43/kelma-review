package tech.kelma.app

import tech.kelma.app.PluginCapability.NotesRead
import tech.kelma.app.PluginCapability.NotesWrite
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.plugin.KelmaNoteTypeEdit.AddField
import tech.kelma.plugin.KelmaNoteTypeEdit.DeleteField
import tech.kelma.plugin.KelmaNoteTypeEdit.MoveField
import tech.kelma.plugin.KelmaNoteTypeEdit.Rename
import tech.kelma.plugin.KelmaNoteTypeEdit.RenameField
import tech.kelma.plugin.KelmaNoteTypeEdit.SetCss
import tech.kelma.plugin.KelmaNoteTypeEdit.SetTemplate
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A plugin changes a note type as its editor does, and the notes follow (part B). */
class PluginNoteTypeEditTest {
    private val fixture = AssistantFixture()
    private val collection = PluginCollectionBridge(fixture.collection, setOf(NotesRead, NotesWrite))
    private val vocab = collection.noteTypes().single { it.name == "Vocab" }

    private fun assertKind(kind: Kind, call: () -> Unit) =
        assertEquals(kind, assertFailsWith<KelmaPluginException> { call() }.kind)

    private fun hund() = collection.notes(listOf("note-hund")).single().fields

    @Test
    fun fieldsMoveWithTheNotesAndTemplatesFollowRenames() {
        val edited = collection.editNoteType(
            vocab.id,
            listOf(
                RenameField("Meaning", "English"),
                AddField("Plural", position = 1),
                MoveField("Article", 0),
                SetTemplate(0, "Read", "<b>{{Word}}</b>", "{{FrontSide}}<hr id=answer>{{English}}"),
                SetCss(".card { color: teal; }"),
                Rename("German words"),
            ),
        )
        assertEquals("German words", edited.name)
        assertEquals(listOf("Article", "Word", "Plural", "English"), edited.fields)
        assertEquals("Read", edited.templates[0].name)
        assertEquals("{{FrontSide}}<hr id=answer>{{English}}", edited.templates[1].back, "a renamed field is renamed")
        assertTrue(edited.css.startsWith(".card { color: teal; }"))
        assertEquals(edited, collection.noteTypes().single { it.id == vocab.id })
        assertEquals(mapOf("Article" to "der", "Word" to "Hund", "Plural" to "", "English" to "dog"), hund())

        collection.editNoteType(vocab.id, listOf(DeleteField("Plural")))
        assertEquals(listOf("Article", "Word", "English"), hund().keys.toList())
    }

    @Test
    fun anEditTheEditorWouldRefuseChangesNothing() {
        assertKind(Kind.Invalid) {
            collection.editNoteType(vocab.id, listOf(Rename("Words"), DeleteField("Word")))
        }
        assertEquals(vocab, collection.noteTypes().single { it.id == vocab.id }, "all or nothing")
        assertKind(Kind.Invalid) { collection.editNoteType(vocab.id, listOf(Rename("cloze"))) }
        assertKind(Kind.Invalid) { collection.editNoteType(vocab.id, listOf(AddField("word"))) }
        assertKind(Kind.Invalid) { collection.editNoteType(vocab.id, listOf(MoveField("Word", 3))) }
        assertKind(Kind.Invalid) { collection.editNoteType(vocab.id, listOf(SetTemplate(1, "Recognise", "x", "y"))) }
        assertKind(Kind.NotFound) { collection.editNoteType(vocab.id, listOf(RenameField("Nope", "Yes"))) }
        assertKind(Kind.NotFound) { collection.editNoteType(vocab.id, listOf(SetTemplate(5, "Five", "x", "y"))) }
        assertKind(Kind.NotFound) { collection.editNoteType(404L, listOf(Rename("Gone"))) }
    }
}
