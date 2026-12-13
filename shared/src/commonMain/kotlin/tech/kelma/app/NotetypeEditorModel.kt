package tech.kelma.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class NotetypeTab(val label: String) {
    Fields("Fields"),
    Cards("Cards"),
    Styling("Styling"),
}

internal enum class TemplateSide(val label: String) {
    Front("Front"),
    Back("Back"),
}

/** A note type in the list, with how many notes use it. */
internal data class NotetypeSummary(val id: Long, val name: String, val noteCount: Int, val cloze: Boolean, val unsynced: Boolean)

/**
 * What the Note types screen works with: the collection as shown (downloaded plus this device's changes),
 * media for previews, and the two writes (both go through the note type outbox).
 */
internal class NotetypeEditorHost(
    val collection: SyncedCollection,
    val unsyncedNotetypeIds: Set<Long>,
    val loadMedia: (String) -> ByteArray?,
    /** Deletes a note type no note uses; returns an error message or null. */
    val delete: suspend (Long) -> String? = { "Note types can't be deleted here" },
    /** Saves a note type (moving notes' fields as [NotetypeFieldMap] says); returns an error message or null. */
    val save: suspend (SyncNotetype, NotetypeFieldMap?) -> String?,
) {
    val summaries: List<NotetypeSummary> by lazy {
        val counts = collection.notes.values.groupingBy(SyncNote::notetypeId).eachCount()
        collection.listedNotetypes().map {
            NotetypeSummary(it.notetypeId, it.name, counts[it.notetypeId] ?: 0, it.definition.isClozeDefinition(), it.notetypeId in unsyncedNotetypeIds)
        }
    }

    fun notetype(id: Long): SyncNotetype? = collection.notetypes[id]

    /** Up to [limit] notes of a type, fullest first: the designer previews with them. */
    fun sampleNotes(id: Long, limit: Int = 20): List<SyncNote> = collection.notes.values
        .filter { it.notetypeId == id }
        .sortedWith(compareByDescending<SyncNote> { note -> note.fields.count(String::isNotBlank) }.thenBy(SyncNote::guid))
        .take(limit)

    /** How many notes of a type have something in the field at [baseIndex] (the delete warning). */
    fun notesUsingField(id: Long, baseIndex: Int): Int =
        collection.notes.values.count { it.notetypeId == id && it.fields.getOrNull(baseIndex)?.isNotBlank() == true }

    fun noteCount(id: Long): Int = collection.notes.values.count { it.notetypeId == id }

    /** How many cards template [ord] of type [id] has made (the warning when it's removed). */
    fun cardCount(id: Long, ord: Int): Int {
        val notes = collection.notes.values.filter { it.notetypeId == id }.mapTo(HashSet(), SyncNote::guid)
        return collection.cards.values.count { it.noteGuid in notes && it.ord == ord }
    }

    fun deckOf(note: SyncNote): String = collection.cards.values.firstOrNull { it.noteGuid == note.guid }?.deckName.orEmpty()
}

/**
 * The open note type and the editor's selection. Edits go to [draft]; nothing is written until Save.
 * Errors from a refused edit (a duplicate field name, deleting the cloze field) land in [message].
 */
@Stable
internal class NotetypeEditorModel {
    var original by mutableStateOf<NotetypeDraft?>(null)
        private set
    var draft by mutableStateOf<NotetypeDraft?>(null)
        private set
    var tab by mutableStateOf(NotetypeTab.Cards)
    var templateIndex by mutableStateOf(0)
    var side by mutableStateOf(TemplateSide.Front)
    var selectedBlock by mutableStateOf<Int?>(null)
    var sourceView by mutableStateOf(false)
    var lightPreview by mutableStateOf(false)
    var sampleIndex by mutableStateOf(0)
    var message by mutableStateOf<String?>(null)
    var messageIsError by mutableStateOf(false)

    val dirty: Boolean get() = draft != null && draft != original

    fun open(notetype: SyncNotetype, tab: NotetypeTab = this.tab) {
        original = NotetypeDraft.of(notetype)
        draft = original
        this.tab = tab
        templateIndex = 0
        side = TemplateSide.Front
        selectedBlock = null
        sampleIndex = 0
    }

    fun close() {
        original = null
        draft = null
    }

    fun discardChanges() {
        draft = original
        selectedBlock = null
        say(null)
    }

    /** Applies an edit to the draft; a refused edit leaves it as it was and says why. */
    fun edit(change: (NotetypeDraft) -> NotetypeDraft) {
        val current = draft ?: return
        try {
            draft = change(current)
            say(null)
        } catch (refused: IllegalArgumentException) {
            say(refused.message ?: "That change isn't possible", error = true)
        }
    }

    fun say(text: String?, error: Boolean = false) {
        message = text
        messageIsError = error
    }

    val template: DraftTemplate? get() = draft?.templates?.getOrNull(templateIndex)

    /** The template side being designed, as HTML. */
    val sideHtml: String get() = template?.let { if (side == TemplateSide.Front) it.front else it.back }.orEmpty()

    fun setSideHtml(html: String) = edit { draft ->
        val template = draft.templates[templateIndex]
        draft.withTemplate(templateIndex, if (side == TemplateSide.Front) template.copy(front = html) else template.copy(back = html))
    }

    fun editLayout(change: (CardLayout) -> CardLayout) {
        setSideHtml(change(CardLayout.parse(sideHtml)).html())
    }

    fun selectTemplate(index: Int) {
        templateIndex = index
        selectedBlock = null
    }

    /** A new card template, a copy of the one open, which opens. */
    fun addTemplate() {
        val before = draft?.templates?.size ?: return
        edit { it.addTemplate(templateIndex) }
        if ((draft?.templates?.size ?: 0) > before) selectTemplate(before)
    }

    fun removeTemplate() {
        edit { it.removeTemplate(templateIndex) }
        templateIndex = templateIndex.coerceAtMost((draft?.templates?.size ?: 1) - 1)
        selectedBlock = null
    }

    fun renameTemplate(name: String) = edit { it.renameTemplate(templateIndex, name) }

    fun selectSide(side: TemplateSide) {
        this.side = side
        selectedBlock = null
    }

    /** The saved version after a successful save. */
    fun saved(notetype: SyncNotetype) {
        original = NotetypeDraft.of(notetype)
        draft = original
        say("Saved. It syncs with your next sync.")
    }
}
