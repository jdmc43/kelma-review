package tech.kelma.app.assistant

import tech.kelma.app.NoteContent
import kotlin.test.Test
import kotlin.test.assertEquals

class AssistantNoteMergeTest {
    private val base = NoteContent("note", listOf("Hund", "dog", "der"), listOf("animal"))

    @Test
    fun aChangeWritesOnlyWhatItChangesOntoTheNoteAsItIsNow() {
        // Two changes prepared from the same note: the gender, then the article.
        val gender = base.copy(fields = listOf("Hund", "dog (m.)", "der"))
        val article = base.copy(fields = listOf("Hund", "dog", "der (masculine)"), tags = listOf("animal", "noun"))
        val afterGender = base.withChanges(base, gender)
        val afterBoth = afterGender.withChanges(base, article)
        assertEquals(listOf("Hund", "dog (m.)", "der (masculine)"), afterBoth.fields)
        assertEquals(listOf("animal", "noun"), afterBoth.tags)
    }

    @Test
    fun aRemovedTagGoesAndTagsAddedElsewhereStay() {
        val now = base.copy(tags = listOf("animal", "a1"))
        val change = base.copy(tags = emptyList())
        assertEquals(listOf("a1"), now.withChanges(base, change).tags)
    }
}
