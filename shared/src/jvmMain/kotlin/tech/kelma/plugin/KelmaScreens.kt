package tech.kelma.plugin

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

    /** The cards selected in Browse, the one it shows first; empty when none is, or Browse isn't showing. */
    fun browseSelectedCards(): List<Long>

    /**
     * Selects these cards in Browse (it shows the first), as clicking and ⌘- or Ctrl-clicking their rows does;
     * false when Browse isn't showing.
     */
    fun selectInBrowse(cardIds: List<Long>): Boolean

    /**
     * Sorts Browse by a column (`question`, `answer`, `deck`, `stage`, `due`, `added` or `tags`), as clicking its
     * title does; false when Browse isn't showing or there's no such column.
     */
    fun sortBrowse(column: String, ascending: Boolean): Boolean

    /**
     * Fills in the Add screen showing: the deck and note type, and the fields and tags given, which replace the
     * screen's or ([append]) are added to them. False when the Add screen isn't showing.
     */
    fun fillAdd(note: KelmaNewNote, append: Boolean): Boolean

    /** The note on the Add screen as it stands (deck, note type, fields and tags); null when it isn't showing. */
    fun addDraft(): KelmaNewNote?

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
