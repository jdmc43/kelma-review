package tech.kelma.plugin

/**
 * The learner's collection as Kelma Review shows it: reading needs the capability `NotesRead`, changing it
 * `NotesWrite`.
 *
 * Every change goes through the app's own paths, exactly as if the learner made it: it syncs, shows at once, and
 * follows the app's rules (a note needs its first field; a deck name must be valid). Results are snapshots, never
 * live objects. Calls block until done: make them from your own threads, never Kelma's UI thread. A failure is a
 * [KelmaPluginException].
 *
 * Kelma identifies a note by its guid and a deck by its name; cards and note types have numeric ids.
 */
interface KelmaCollection {
    /** The guids of the notes a Browse search finds, in Browse's order. */
    fun searchNotes(query: String): List<String>

    /** The ids of the cards a Browse search finds, in Browse's order. */
    fun searchCards(query: String): List<Long>

    /** These notes, in the order asked; a guid that doesn't exist is left out. */
    fun notes(guids: List<String>): List<KelmaNote>

    /** These cards, in the order asked; an id that doesn't exist is left out. */
    fun cards(ids: List<Long>): List<KelmaCardInfo>

    /** Every deck, in name order. */
    fun decks(): List<KelmaDeck>

    /** Each deck's counts for today, as the deck list shows them; a deck that doesn't exist is left out. */
    fun deckCounts(decks: List<String>): List<KelmaDeckCounts>

    /** The ids of the cards [deck] (with its subdecks) has to study today, in the order the reviewer shows them. */
    fun queue(deck: String): List<Long>

    /** The options [deck] is studied with: its preset's, or its own. */
    fun deckOptions(deck: String): KelmaDeckOptions

    /** Every deck options preset, in name order. */
    fun presets(): List<KelmaPreset>

    /** How many answers were given today; the learner's day starts at their day-start hour. */
    fun reviewedToday(): Int

    /** How many answers were given each day, newest first, by the day's ISO date (`2026-08-10`). */
    fun reviewedByDay(): Map<String, Int>

    /** Every note type, in name order. */
    fun noteTypes(): List<KelmaNoteType>

    /** The names of the collection's media files. */
    fun mediaNames(): List<String>

    /** A media file's bytes, or null when the collection has no such file (or it hasn't downloaded yet). */
    fun readMedia(name: String): ByteArray?

    /** The deck [deck] (null: every deck) as an Anki package (`.apkg`), as Export writes it. */
    fun exportPackage(deck: String?, withScheduling: Boolean, withMedia: Boolean): ByteArray

    /** A card's question and answer as the reviewer shows them, with its note type's CSS; null when it is gone. */
    fun render(cardId: Long): KelmaRenderedCard?

    /** What each answer (1 Forgot to 4 Quick) would do to a card now, as the answer buttons show it. */
    fun nextReviews(cardId: Long): List<KelmaNextReview>

    /** These cards' answers, oldest first. */
    fun reviews(cardIds: List<Long>): List<KelmaReview>

    /** Every answer after [afterMillis], oldest first. */
    fun reviewsSince(afterMillis: Long): List<KelmaReview>

    /** Adds notes, as the Add screen does, and their cards. All are checked before any is added. */
    fun addNotes(notes: List<KelmaNewNote>): List<KelmaAddedNote>

    /** Changes a note: the fields named in [fields] (others keep theirs) and, unless null, its tags. */
    fun updateNote(guid: String, fields: Map<String, String>, tags: List<String>?)

    /** Deletes notes and their cards. */
    fun deleteNotes(guids: List<String>)

    /** Adds tags to notes (a note keeps a tag it already has). */
    fun addTags(guids: List<String>, tags: List<String>)

    /** Removes tags from notes, ignoring case as Browse does. */
    fun removeTags(guids: List<String>, tags: List<String>)

    /** Moves cards to a deck, which is made when it doesn't exist. */
    fun moveCards(ids: List<Long>, deck: String)

    /** Suspends or unsuspends cards. */
    fun setSuspended(ids: List<Long>, suspended: Boolean)

    /** Answers a card (1 Forgot, 2 Slow, 3 Normal, 4 Quick), as the reviewer records an answer. */
    fun answer(cardId: Long, answer: Int, takenMillis: Long)

    /** Reset Card: each card starts again as new. */
    fun reset(ids: List<Long>)

    /** Set Due Date: each card is due [daysFromToday] days after today. */
    fun setDueDate(ids: List<Long>, daysFromToday: Int)

    /** Flags cards (0 removes the flag; 1 red to 7 purple). */
    fun setFlag(ids: List<Long>, flag: Int)

    /** Buries cards until tomorrow, or unburies them. */
    fun setBuried(ids: List<Long>, buried: Boolean)

    /** Makes a deck (and its parents, for a name with `::`). */
    fun createDeck(name: String)

    /** Deletes a deck, as its gear's Delete does. */
    fun deleteDeck(name: String)

    /** Renames a deck and its subdecks, as its gear's Rename does; their cards, options and history go with them. */
    fun renameDeck(from: String, to: String)

    /** Saves [deck]'s options as the Options screen does: into its preset (every deck using it), or its own. */
    fun saveDeckOptions(deck: String, options: KelmaDeckOptions)

    /** Makes a preset, which no deck uses yet, with [options] or (null) the options a new deck gets. */
    fun createPreset(name: String, options: KelmaDeckOptions?): KelmaPreset

    /** Makes a preset with all of preset [id]'s options, including those plugins don't see. */
    fun clonePreset(id: String, name: String): KelmaPreset

    /** Changes a preset's options, for every deck that uses it. */
    fun updatePreset(id: String, options: KelmaDeckOptions)

    fun renamePreset(id: String, name: String)

    /** Deletes a preset; the decks that used it keep its options as their own. */
    fun deletePreset(id: String)

    /** Has [deck] use preset [id], or its own options again (null). */
    fun assignPreset(deck: String, id: String?)

    /** Makes a note type, as the Note types screen does, and returns it as saved. */
    fun createNoteType(noteType: KelmaNewNoteType): KelmaNoteType

    /**
     * Changes a note type as its editor does, and returns it as saved. The [edits] apply in order and save at once:
     * all of them, or none when one breaks the editor's rules.
     */
    fun editNoteType(id: Long, edits: List<KelmaNoteTypeEdit>): KelmaNoteType

    /**
     * Adds a media file and returns the name it is saved under: [name], or a new one when the collection already
     * has a different file called [name].
     */
    fun storeMedia(name: String, bytes: ByteArray): String

    /**
     * Deletes a media file this device added that hasn't synced yet and no note uses; nothing happens when the
     * collection has no such file. KelmaSync keeps media once it has synced, so deleting that is refused.
     */
    fun deleteMedia(name: String)

    /** Imports a file as Import does: an Anki package (`.apkg`, `.colpkg`), Kelma's JSON, or text (by [filename]). */
    fun importFile(filename: String, bytes: ByteArray): KelmaImported
}

/** A note: its fields by name (in the note type's order) and tags. */
data class KelmaNote(
    val guid: String,
    val noteTypeId: Long,
    val fields: Map<String, String>,
    val tags: List<String>,
    /** When the note last changed (ms since 1970). */
    val modifiedAtMillis: Long,
    val cardIds: List<Long>,
)

/** A card and where it stands. A new card has no due time, interval or memory yet. */
data class KelmaCardInfo(
    val id: Long,
    val noteGuid: String,
    val deck: String,
    /** The card's template, by index in its note type. */
    val template: Int,
    /** `new`, `learning`, `review` or `relearning`. */
    val phase: String,
    val suspended: Boolean,
    val buried: Boolean,
    /** 0 for none, else the flag's number (1 red, 2 orange, 3 green, 4 blue, 5 pink, 6 turquoise, 7 purple). */
    val flag: Int,
    /** When it is due (ms since 1970), or null for a new card. */
    val dueAtMillis: Long?,
    /** Days between its last review and its due day; 0 for a new or learning card. */
    val intervalDays: Int,
    /** FSRS memory: stability in days and difficulty (1–10), or null for a new card. */
    val stability: Double?,
    val difficulty: Double?,
    val reviews: Int,
    val lapses: Int,
    val modifiedAtMillis: Long,
)

/**
 * A card's two sides as the reviewer shows them, and the CSS that styles them. The reviewer shows [answer] below the
 * question, so it doesn't repeat the question (a template's `{{FrontSide}}`).
 */
data class KelmaRenderedCard(val question: String, val answer: String, val css: String)

/** What an answer would do now: when the card would be due, and the interval that is. */
data class KelmaNextReview(val answer: Int, val dueAtMillis: Long, val intervalDays: Int)

/** One answer from a card's history. */
data class KelmaReview(
    /** When it was answered (ms since 1970), which is also its id. */
    val id: Long,
    val cardId: Long,
    /** 1 Forgot, 2 Slow, 3 Normal, 4 Quick. */
    val answer: Int,
    val takenMillis: Long,
    /** The interval it set and the one before, in days; 0 until KelmaSync knows them. */
    val intervalDays: Int,
    val previousIntervalDays: Int,
    /** `learning`, `review`, `relearning`, `early` or `manual`; null when not yet known. */
    val kind: String?,
)

/** A deck, by its full name (`Parent::Child`), and the id of the preset it uses (null: its own options). */
data class KelmaDeck @JvmOverloads constructor(val name: String, val presetId: String? = null)

/** A note type: its fields in order, its card templates, and their styling. */
data class KelmaNoteType(
    val id: Long,
    val name: String,
    val cloze: Boolean,
    val fields: List<String>,
    val templates: List<KelmaTemplate>,
    val css: String,
)

/** A card template: its front and back HTML, with `{{Field}}` references. */
data class KelmaTemplate(val name: String, val front: String, val back: String)

/** A note to add: its deck, note type and fields by name (unknown names are refused), and tags. */
data class KelmaNewNote @JvmOverloads constructor(
    val deck: String,
    val noteTypeId: Long,
    val fields: Map<String, String>,
    val tags: List<String> = emptyList(),
)

/** What an import added. */
data class KelmaImported(val notes: Int, val cards: Int, val reviews: Int, val media: Int, val warnings: List<String>)

/** An added note and the cards it made. */
data class KelmaAddedNote(val guid: String, val cardIds: List<Long>)

/** A note type to make: its name, fields, templates and styling; [cloze] for cloze deletions. */
data class KelmaNewNoteType @JvmOverloads constructor(
    val name: String,
    val fields: List<String>,
    val templates: List<KelmaTemplate>,
    val css: String = "",
    val cloze: Boolean = false,
)

/**
 * Kelma's screens (capability `Screens`). Each call does what the app's own buttons and keys do there, and returns
 * at once; the screen follows a moment later.
 */
interface KelmaScreens {
    /** Browse, showing what [query] finds. */
    fun browse(query: String)

    /** The Add screen, filled in with [note]; the learner checks it and adds it. */
    fun add(note: KelmaNewNote)

    /** The screen showing, as plugin commands name it: `decks`, `deck-overview`, `review`, `add`, `browse`, … */
    fun current(): String

    /** The card selected in Browse (null: none); also null when Browse isn't showing. */
    fun browseSelection(): Long?

    /** Selects a card in Browse, as clicking its row does; false when Browse isn't showing. */
    fun selectInBrowse(cardId: Long): Boolean

    /**
     * Fills in the Add screen showing: the deck and note type, and the fields and tags given, which replace the
     * screen's or ([append]) are added to them. False when the Add screen isn't showing.
     */
    fun fillAdd(note: KelmaNewNote, append: Boolean): Boolean

    /** A note's editor: Browse, showing the note with its first card selected. */
    fun editNote(guid: String)

    /** The deck list. */
    fun deckList()

    /** A deck's overview (phones, which have none, study it); false when there's no such deck. */
    fun deckOverview(deck: String): Boolean

    /** Studies a deck; false when there's no such deck. */
    fun study(deck: String): Boolean

    /** The reviewer as it shows now, or null when it isn't showing. */
    fun reviewer(): KelmaReviewerState?

    /** In the reviewer, the card's question again; false when the reviewer shows no card. */
    fun showQuestion(): Boolean

    /** In the reviewer, the card's answer, as Show Answer does; false when the reviewer shows no card. */
    fun showAnswer(): Boolean

    /** In the reviewer, answers the card (1 Forgot to 4 Quick) as its button does; false unless its answer shows. */
    fun answer(answer: Int): Boolean

    /** In the reviewer, times the card from now; false when the reviewer shows no card. */
    fun restartTimer(): Boolean

    /** In the reviewer, plays the side's audio again; false when the reviewer shows no card. */
    fun replayAudio(): Boolean

    /** In the reviewer, Undo (which asks first when the learner chose so); false when there's nothing to undo. */
    fun undo(): Boolean

    /** The import dialog for the file at [path], or (null) the file chooser, as Import does. */
    fun importFile(path: String?)

    /** Quits Kelma Review. */
    fun quit()
}

/** The reviewer: its deck, the card it shows (null while it waits or when done), and whether the answer shows. */
data class KelmaReviewerState(val deck: String, val cardId: Long?, val answerShown: Boolean, val canUndo: Boolean)

/**
 * The plugin's own small store, kept with Kelma Review and deleted when the plugin is uninstalled. Values are
 * JSON-compatible: null, Boolean, Number, String, and List and Map<String, *> of these.
 */
interface KelmaSettings {
    fun get(key: String): Any?

    fun put(key: String, value: Any?)

    fun remove(key: String)

    fun keys(): Set<String>
}

/** A call into Kelma that failed: [kind] says how, the message says why in words for the learner. */
class KelmaPluginException(val kind: Kind, message: String) : RuntimeException(message) {
    enum class Kind {
        /** A note, card, deck, note type or file that doesn't exist. */
        NotFound,

        /** The request breaks a rule, such as a note without its first field. */
        Invalid,

        /** The plugin's manifest doesn't declare the capability the call needs. */
        NotAllowed,

        /** Kelma can't do it now: no collection is open, or the call came on Kelma's UI thread. */
        Unavailable,
    }
}
