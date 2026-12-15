package tech.kelma.app.words

/** A card of a note a word links to, as this device schedules it. */
internal data class WordNoteCard(val ord: Int, val stage: WordStage?, val suspended: Boolean, val dueAtMillis: Long?)

/** A note a word links to: its first two fields as text, its deck, its cards, and how the link was made. */
internal data class WordNote(val guid: String, val front: String, val back: String, val deck: String, val how: String, val cards: List<WordNoteCard>)

/** What the app knows of a note (its fields as plain text, deck, cards); null when it isn't in the collection. */
internal fun interface NoteLookup {
    fun note(guid: String): Pair<Triple<String, String, String>, List<WordNoteCard>>?
}

/**
 * A word in full: its row, the lexicon's entry, its forms as a table, its notes, (Arabic script) what else its plain
 * spelling can be, and its headword's and forms' romanizations (a language written in another script).
 */
internal data class WordDetail(
    val row: WordRow,
    val entry: LemmaEntry?,
    val forms: FormsTable,
    val notes: List<WordNote>,
    val mark: WordMark?,
    val plainAlso: List<LemmaHit>,
    val romanizations: LemmaRomanizations = LemmaRomanizations(null, emptyMap()),
)

internal fun wordDetail(row: WordRow, net: WordNet, data: WordData, notes: NoteLookup): WordDetail {
    val learner = LearnerNet(net, data.forms, data.userLemmas)
    val entry = learner.lemma(row.id)
    val links = data.links.filter { it.lemma == row.id }
    val linkedNotes = links.mapNotNull { link ->
        notes.note(link.note)?.let { (text, cards) -> WordNote(link.note, text.first, text.second, text.third, link.how, cards) }
    }
    // Written without vowels, the headword can also be these words (Arabic script: other lemmas under its key).
    val plain = stripArabicMarks(row.headword)
    val plainAlso = if (plain != row.headword) learner.lookup(plain).filter { it.id != row.id && it.via == "" } else emptyList()
    val headword = entry?.spelling ?: row.headword
    val forms = entry?.forms.orEmpty()
    return WordDetail(
        row, entry, formsTable(forms, headword, entry?.pos ?: row.pos), linkedNotes, data.marks.firstOrNull { it.lemma == row.id },
        plainAlso, romanizationsOf(headword, forms, net.language, net),
    )
}

/** A lemma the learner doesn't have yet, as a row (to open it from Next to learn or a search). */
internal fun lemmaRow(entry: LemmaEntry): WordRow =
    WordRow(entry.id, entry.spelling, entry.pos, "", null, null, 0, entry.rank, false, emptyList(), 0)
