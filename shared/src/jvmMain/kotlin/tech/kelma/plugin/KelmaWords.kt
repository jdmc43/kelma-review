package tech.kelma.plugin

/**
 * A language's words as Kelma Review keeps them (Words): KelmaSync's word tables with this device's changes on top,
 * and the cards of the notes they link to as this device schedules them. Lemma ids are the Kelma lexicon's
 * (`de:Haus`, `ar:عَلَّمَ`) or the learner's own (`user:de:moin`); [language] is a lexicon code (`de`, `ary`).
 */
data class KelmaWords(
    val language: String,
    val marks: List<KelmaWordMark>,
    val links: List<KelmaWordLink>,
    val forms: List<KelmaWordForm>,
    val userLemmas: List<KelmaUserLemma>,
    val meanings: List<KelmaWordMeaning>,
    val cards: List<KelmaWordCard>,
)

/** The learner said so: a stage (`unreviewed`, `inreview`, `memorizing`, `stable`) or `ignored`, at [atMillis]. */
data class KelmaWordMark(val lemma: String, val state: String, val atMillis: Long)

/** This note teaches this word; [how]: `card-maker`, `linker`, `import`, `auto` or `migration`. */
data class KelmaWordLink(val lemma: String, val noteGuid: String, val how: String, val atMillis: Long)

/** The learner's correction: [form] is ([action] `add`) or isn't (`remove`) a form of [lemma]. */
data class KelmaWordForm(val form: String, val lemma: String, val action: String)

/** A word the lexicon doesn't have, the learner's own. */
data class KelmaUserLemma(val lemma: String, val headword: String, val pos: String, val forms: List<String>)

/** A word's meaning; [source] `you` (the learner's, never replaced by Kelma's) or `kelma`. */
data class KelmaWordMeaning(val lemma: String, val meaning: String, val source: String)

/** A card of a linked note: its phase (`new`, `learning`, `review`, `relearning`), interval and last review. */
data class KelmaWordCard(
    val noteGuid: String,
    val cardId: Long,
    val template: Int,
    val phase: String,
    val scheduledDays: Long,
    val suspended: Boolean,
    /** When it was last reviewed (ms since 1970), or 0. */
    val lastReviewMillis: Long,
)

/**
 * A word operation, as KelmaSync takes them: [op] is `mark` (with [state], [atMillis]), `unmark` ([atMillis]),
 * `link`/`unlink` ([noteGuid], [how], [atMillis]), `addForm`/`removeForm`/`clearForm` ([form]), `addLemma`
 * ([headword], [pos], [forms]; a `user:` lemma), `removeLemma`, `setMeaning` ([meaning], [source]) or
 * `clearMeaning`. [id] is a UUID: the same operation sent twice is applied once.
 */
data class KelmaWordOperation(
    val id: String,
    val op: String,
    val language: String,
    val lemma: String,
    val state: String? = null,
    val atMillis: Long? = null,
    val noteGuid: String? = null,
    val how: String? = null,
    val form: String? = null,
    val headword: String? = null,
    val pos: String? = null,
    val forms: List<String>? = null,
    val meaning: String? = null,
    val source: String? = null,
)

/** Whether an operation was recorded ([recorded]; KelmaSync applies it at the next sync), else why not ([error]). */
data class KelmaWordResult(val id: String, val recorded: Boolean, val error: String)
