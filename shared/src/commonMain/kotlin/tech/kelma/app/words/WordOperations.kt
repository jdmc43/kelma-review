package tech.kelma.app.words

import kotlinx.serialization.Serializable

/**
 * A learner's word operation (KelmaSync's POST /v2/words/ops): mark/unmark (the later [at] wins), link/unlink a
 * note, form corrections, their own lemmas, meanings. [id] is a UUID: sending it again changes nothing.
 */
@Serializable
internal data class WordOperation(
    val id: String,
    val op: String,
    val language: String,
    val lemma: String,
    val state: String? = null,
    val at: Long? = null,
    val note: String? = null,
    val how: String? = null,
    val form: String? = null,
    val headword: String? = null,
    val pos: String? = null,
    val forms: List<String>? = null,
    val meaning: String? = null,
    val source: String? = null,
)

internal val LinkHows = setOf("card-maker", "linker", "import", "auto", "migration")
internal val MeaningSources = setOf("you", "kelma")
// KelmaSync's limits, in UTF-8 bytes as it counts them (300 bytes: about 150 Arabic letters).
private const val MaxText = 300
private const val MaxMeaning = 2000
private const val MaxForms = 200
private const val MaxPos = 40

private fun text(value: String?, max: Int = MaxText): Boolean {
    val clean = value?.trim().orEmpty()
    return clean.isNotEmpty() && clean.encodeToByteArray().size <= max && clean.none { it == '\u0000' || it == '\n' || it == '\r' }
}

/** Why KelmaSync would refuse an operation ("" when it is fine): the same rules as its validateWordOperation. */
internal fun WordOperation.error(): String {
    if (!text(lemma)) return "lemma is required"
    val dated = (at ?: 0) > 0
    return when (op) {
        "mark" -> if (WordStage.of(state) != null && dated) "" else "mark needs a state and at"
        "unmark" -> if (dated) "" else "unmark needs at"
        "link" -> if (text(note) && how in LinkHows && dated) "" else "link needs a note, how and at"
        "unlink" -> if (text(note)) "" else "unlink needs a note"
        "addForm", "removeForm", "clearForm" -> if (text(form)) "" else "$op needs a form"
        "addLemma" -> if (lemma.startsWith("user:") && text(headword) && (pos?.encodeToByteArray()?.size ?: 0) <= MaxPos &&
            (forms?.size ?: 0) <= MaxForms && forms.orEmpty().all { text(it) }
        ) "" else "addLemma needs a user: lemma and a headword"
        "removeLemma" -> if (lemma.startsWith("user:")) "" else "removeLemma needs a user: lemma"
        "setMeaning" -> if (text(meaning, MaxMeaning) && source in MeaningSources) "" else "setMeaning needs a meaning and a source"
        "clearMeaning" -> ""
        else -> "unknown op $op"
    }
}

/**
 * A learner's word tables for one language, changed by operations exactly as KelmaSync changes its rows (the
 * shared `ops` fixture). Removed rows are kept (deleted) so a later operation compares against them.
 */
internal class WordTables(data: WordData = WordData()) {
    private val marks = LinkedHashMap<String, WordMark>()
    private val links = LinkedHashMap<String, WordLink>()
    private val forms = LinkedHashMap<String, WordFormCorrection>()
    private val userLemmas = LinkedHashMap<String, UserLemma>()
    private val meanings = LinkedHashMap<String, WordMeaning>()

    init {
        data.marks.forEach { marks[it.lemma] = it }
        data.links.forEach { links[linkKey(it.lemma, it.note)] = it }
        data.forms.forEach { forms[formKey(it.form, it.lemma)] = it }
        data.userLemmas.forEach { userLemmas[it.lemma] = it }
        data.meanings.forEach { meanings[it.lemma] = it }
    }

    /** Applies one operation; whether it changed anything (false also for one KelmaSync would refuse). */
    fun apply(op: WordOperation): Boolean {
        if (op.error().isNotEmpty()) return false
        val lemma = op.lemma.trim()
        return when (op.op) {
            "mark" -> mark(lemma, op)
            "unmark" -> unmark(lemma, op.at ?: 0)
            "link" -> link(lemma, op)
            "unlink" -> remove(links, linkKey(lemma, op.note.orEmpty().trim()), { it.deleted }, { it.copy(deleted = true) })
            "addForm", "removeForm" -> form(lemma, op)
            "clearForm" -> remove(forms, formKey(op.form.orEmpty().trim(), lemma), { it.deleted }, { it.copy(deleted = true) })
            "addLemma" -> {
                userLemmas[lemma] = UserLemma(lemma, op.headword.orEmpty().trim(), op.pos.orEmpty().trim(), op.forms.orEmpty())
                true
            }
            "removeLemma" -> remove(userLemmas, lemma, { it.deleted }, { it.copy(deleted = true) })
            "setMeaning" -> meaning(lemma, op)
            "clearMeaning" -> remove(meanings, lemma, { it.deleted }, { it.copy(deleted = true) })
            else -> false
        }
    }

    private fun mark(lemma: String, op: WordOperation): Boolean {
        val at = op.at ?: 0
        val had = marks[lemma]
        if (had != null && had.at > at) return false
        marks[lemma] = WordMark(lemma, op.state.orEmpty(), at)
        return true
    }

    private fun unmark(lemma: String, at: Long): Boolean {
        val had = marks[lemma]
        if (had == null || had.deleted || had.at > at) return false
        marks[lemma] = had.copy(deleted = true, at = at)
        return true
    }

    private fun link(lemma: String, op: WordOperation): Boolean {
        val note = op.note.orEmpty().trim()
        val key = linkKey(lemma, note)
        val had = links[key]
        if (had != null && !had.deleted && had.how == op.how) return false
        links[key] = WordLink(lemma, note, op.how.orEmpty(), op.at ?: 0)
        return true
    }

    private fun form(lemma: String, op: WordOperation): Boolean {
        val form = op.form.orEmpty().trim()
        val action = if (op.op == "addForm") "add" else "remove"
        val key = formKey(form, lemma)
        val had = forms[key]
        if (had != null && !had.deleted && had.action == action) return false
        forms[key] = WordFormCorrection(form, lemma, action)
        return true
    }

    private fun meaning(lemma: String, op: WordOperation): Boolean {
        val had = meanings[lemma]
        if (had != null && !had.deleted && had.source == "you" && op.source == "kelma") return false
        meanings[lemma] = WordMeaning(lemma, op.meaning.orEmpty().trim(), op.source.orEmpty())
        return true
    }

    private fun <T> remove(map: MutableMap<String, T>, key: String, deleted: (T) -> Boolean, gone: (T) -> T): Boolean {
        val had = map[key] ?: return false
        if (deleted(had)) return false
        map[key] = gone(had)
        return true
    }

    /** The live rows (cards are not the tables'). */
    fun data(cards: List<WordCard> = emptyList()): WordData = WordData(
        marks = marks.values.filterNot { it.deleted },
        links = links.values.filterNot { it.deleted },
        forms = forms.values.filterNot { it.deleted },
        userLemmas = userLemmas.values.filterNot { it.deleted },
        meanings = meanings.values.filterNot { it.deleted },
        cards = cards,
    )

    private companion object {
        fun linkKey(lemma: String, note: String) = "$lemma\u0000$note"
        fun formKey(form: String, lemma: String) = "$form\u0000$lemma"
    }
}
