package tech.kelma.app.words

import tech.kelma.app.SyncedCollection

/** A lemma a hard card teaches: its headword, forms (as Words shows them), and the lemmas it may be confused with. */
internal data class HardCardLemma(
    val id: String,
    val language: String,
    val headword: String,
    val pos: String,
    val forms: FormsTable,
    val romanizations: LemmaRomanizations,
    val confusables: List<Confusable>,
)

/** What the hard-card panel shows from the learner's lemmas: the card's lemmas and an example from another card. */
internal data class HardCardWords(val lemmas: List<HardCardLemma>, val example: String?)

/**
 * The lemmas a note teaches in one language (its links, or a one-word field the net knows), each with its forms and
 * the learner's lemmas it may be confused with, and an example sentence from another of the learner's notes.
 */
internal fun hardCardWords(
    noteGuid: String,
    language: String,
    net: WordNet,
    data: WordData,
    collection: SyncedCollection,
): HardCardWords? {
    val note = collection.notes[noteGuid] ?: return null
    val fields = note.fields.map(::noteFieldText)
    val learnerNet = LearnerNet(net, data.forms, data.userLemmas)
    val linked = data.links.filter { it.note == noteGuid }.map { it.lemma }.distinct()
    // A note not linked yet: a field that is one word the net knows (the card's word, as Link my cards would find).
    val ids = linked.ifEmpty {
        fields.take(2).filter { it.isNotBlank() && ' ' !in it.trim() }
            .firstNotNullOfOrNull { field -> learnerNet.lookup(field).firstOrNull { it.via == "" }?.id }
            ?.let(::listOf).orEmpty()
    }
    if (ids.isEmpty()) return null
    val meanings = LemmaMeanings(data, collection)
    val learner = lemmaStates(data).map { (id, state) ->
        LearnerLemma(id, headwordOf(id), state.state, meanings.of(id))
    }
    val unspaced = language in UnspacedLanguages
    val lemmas = ids.map { id ->
        val entry = learnerNet.lemma(id)
        val headword = entry?.spelling ?: headwordOf(id)
        val own = learner.firstOrNull { it.id == id }
            ?: LearnerLemma(id, headword, null, meanings.of(id))
        // This card's own other side means it too (a lemma's first card is often the one being learned).
        val meaning = listOf(own.meaning, otherSide(fields, headword)).filter { it.isNotBlank() }.joinToString("; ")
        val forms = entry?.forms.orEmpty()
        HardCardLemma(
            id, language, headword, entry?.pos.orEmpty(), formsTable(forms, headword, entry?.pos.orEmpty()),
            romanizationsOf(headword, forms, language, net),
            confusables(own.copy(meaning = meaning), learner, net::keyOf, unspaced).map { confusable ->
                confusable.copy(roman = romanizationsOf(confusable.headword, emptyList(), language, net).headword)
            },
        )
    }
    val example = exampleSentence(collection, noteGuid, unspaced, lemmas.flatMap { lemma ->
        listOf(lemma.headword) + learnerNet.lemma(lemma.id)?.forms.orEmpty().map { it.form }
    })
    return HardCardWords(lemmas, example)
}

internal val UnspacedLanguages = setOf("zh", "ja", "yue", "th")

/** A lemma id's headword without a lookup: `de:Haus` → Haus, `ar:أَنَّ:conj` → أَنَّ, `user:de:moin` → moin. */
private fun headwordOf(id: String): String {
    val parts = id.split(':')
    return if (parts.firstOrNull() == "user") parts.drop(2).joinToString(":") else parts.getOrNull(1) ?: id
}

/** What each lemma means to the learner: their own meaning, or the other side of the notes it is linked to. */
private class LemmaMeanings(data: WordData, private val collection: SyncedCollection) {
    private val own = data.meanings.filter { it.meaning.isNotBlank() }.associate { it.lemma to it.meaning }
    private val notes = data.links.groupBy({ it.lemma }, { it.note })

    fun of(id: String): String = own[id] ?: notes[id].orEmpty().asSequence()
        .mapNotNull { guid -> collection.notes[guid]?.fields?.take(2)?.map(::noteFieldText) }
        .map { fields -> otherSide(fields, headwordOf(id)) }
        .filter { it.isNotBlank() }.distinct().take(2).joinToString("; ")
}

/** Of a note's first two fields, the one that isn't the word (its meaning), or "" when neither or both are. */
private fun otherSide(fields: List<String>, headword: String): String {
    val word = foldKey(stripArabicMarks(headword).lowercase())
    val sides = fields.take(2).map { it to foldKey(stripArabicMarks(it).lowercase()).contains(word) }
    return sides.filter { !it.second }.singleOrNull()?.takeIf { sides.any { side -> side.second } }?.first.orEmpty()
}

/**
 * A sentence from another of the learner's notes using one of [forms] as a word (a field of four words or more, at
 * most 160 characters; [unspaced] text anywhere in it), or null.
 */
private fun exampleSentence(
    collection: SyncedCollection,
    noteGuid: String,
    unspaced: Boolean,
    forms: List<String>,
): String? {
    val needles = forms.map { foldKey(stripArabicMarks(it).lowercase()) }.filter { it.isNotBlank() }.distinct()
    if (needles.isEmpty()) return null
    return collection.notes.values.asSequence().filter { it.guid != noteGuid }
        .flatMap { note -> note.fields.asSequence().map(::noteFieldText) }
        .filter { text -> text.length <= 160 && (if (unspaced) text.length >= 6 else text.trim().split(' ').size >= 4) }
        .firstOrNull { text ->
            val folded = foldKey(stripArabicMarks(text).lowercase())
            if (unspaced) {
                needles.any { it in folded && it != folded }
            } else {
                val words = folded.split(NonWord).toSet()
                needles.any { it in words }
            }
        }
}

private val NonWord = Regex("[^\\p{L}\\p{M}']+")
