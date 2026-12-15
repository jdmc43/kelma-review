package tech.kelma.app.words

/**
 * A lemma's forms as tables, from the lexicon's grammatical tags, by the kind of word they show:
 * - a verb: its persons by its main tenses, a past by gender where persons don't mark it (Russian's), and its
 *   non-finite forms (infinitive, participles, gerund) ([verbGrids]);
 * - an adjective: its degrees, and its declension: cases by gender and plural (German's strong declension),
 *   or without cases, genders by number;
 * - a noun and the rest: cases by number, else number alone.
 *
 * The headword fills its own cells (the lexicon lists them: Haus, nominative singular); a lexicon that doesn't
 * puts it in the citation cell (a noun's singular, an adjective's masculine singular, a verb's infinitive).
 * Forms that fit no cell are listed apart ([others]): other spellings, older or regional forms. Not listed
 * (a lookup still finds them): a verb's declined participles, an adjective's declined comparatives and
 * superlatives, forms with an attached pronoun (háblame, Arabic's كَتَبَهُ).
 */
internal data class FormsTable(val grids: List<FormsGrid>, val others: List<LemmaForm>) {
    val isEmpty: Boolean get() = grids.isEmpty() && others.isEmpty()
}

/** One table: its title (empty: the word's main one), column heads (none: labelled rows of one cell), rows. */
internal data class FormsGrid(val title: String, val columns: List<String>, val rows: List<FormsRow>)

internal data class FormsRow(val label: String, val cells: List<List<String>>)

/** One of a form's taggings ("dative plural") as a set of tags. */
internal data class TaggedForm(val form: String, val tags: Set<String>)

internal val Numbers = listOf("singular", "dual", "plural")
internal val Cases = listOf(
    "nominative", "accusative", "genitive", "dative", "instrumental", "prepositional", "locative", "vocative",
)
internal val Genders = listOf("masculine", "feminine", "neuter")
internal val Persons = listOf("first-person", "second-person", "third-person")
private val Degrees = listOf("comparative", "superlative")

// Never a cell: another spelling, an older, rarer or regional form, a variant of another person (vos, usted).
private val Variants = setOf(
    "alt-of", "alternative", "archaic", "obsolete", "dated", "rare", "nonstandard", "misspelling", "colloquial",
    "dialectal", "regional", "poetic", "literary", "uncommon", "proscribed", "pronunciation-spelling", "slang",
    "humorous", "derogatory", "contraction", "enclitic", "abbreviation", "interrogative", "negative",
    "with-voseo", "vos-form", "with-vos", "second-person-semantically",
)

/** A tagging a table may use: no variant's tag, no region's (Brazil, UK: capitalised). */
private fun Set<String>.forCells(): Boolean = none { it in Variants || it.first().isUpperCase() }

/** An attached pronoun (Spanish háblame, Arabic's object and possessive suffixes). */
private fun Set<String>.withPronoun(): Boolean =
    any { it == "combined-form" || it == "possessive" || it.startsWith("object-") }

private fun Set<String>.inflected(): Boolean =
    any { it in Cases || it in Genders || it in Numbers || it == "inflected" }

/** A tagging's number: dual before plural before singular (Wiktionary tags an Arabic dual singular too). */
internal fun Set<String>.number(): String? = when {
    "dual" in this -> "dual"
    "plural" in this -> "plural"
    "singular" in this -> "singular"
    else -> null
}

internal fun String.title(): String = replaceFirstChar { it.uppercase() }

internal fun tagWords(tags: String): Set<String> = tags.split(' ').filter { it.isNotBlank() }.toSet()

/** A cell: the forms of the taggings that match, the plainest tagging first (then the lexicon's order), two at most. */
internal fun cell(tagged: List<TaggedForm>, matches: (Set<String>) -> Boolean): List<String> {
    val forms = tagged.filter { matches(it.tags) }
        // Arabic: the indefinite and definite before the construct state.
        .sortedWith(compareBy({ "construct" in it.tags }, { it.tags.size }))
        .map { it.form }.distinct()
    // Arabic script: a spelling without marks beside its vowelled one adds nothing (أكتب, أَكْتُبُ).
    val vowelled = forms.filter { stripArabicMarks(it) != it }.map(::stripArabicMarks).toSet()
    return forms.filterNot { it in vowelled }.take(2)
}

private enum class WordKind { Verb, Adjective, Other }

internal fun formsTable(forms: List<LemmaForm>, headword: String = "", pos: String = ""): FormsTable {
    val tagged = forms.flatMap { form -> form.tags.map { TaggedForm(form.form, tagWords(it)) } }
    // A form with a pronoun joined by a hyphen (French parle-lui, parlez-vous) is no cell either.
    val joined = { form: String -> '-' in form && '-' !in headword }
    // Darija's Latin spellings (klit beside كليت) are the forms' romanizations, not forms of their own.
    val usable = tagged.filter { it.tags.forCells() && !it.tags.withPronoun() && !joined(it.form) && "latin" !in it.tags }
    // Whether the lexicon gives the headword's own cells (else it goes first in its citation cell).
    val ownCells = forms.any { it.form == headword && it.tags.isNotEmpty() }
    val parts = pos.split(' ').toSet()
    val degrees = usable.any { t -> t.tags.any { it in Degrees } }
    val genders = Genders.count { gender -> usable.any { gender in it.tags } }
    val kind = when {
        "verb" in parts && usable.count { t -> t.tags.any { it in Persons } } >= 3 -> WordKind.Verb
        // An adjective shows degrees or agrees in gender (French maison, a noun too, has one gender: a noun's table).
        "adj" in parts && (degrees || genders >= 2) -> WordKind.Adjective
        else -> WordKind.Other
    }
    val citation = Citation(headword, ownCells).takeIf { headword.isNotBlank() }
    val grids = when (kind) {
        WordKind.Verb -> verbGrids(usable, citation?.takeUnless { ownCells }?.headword)
        WordKind.Adjective -> adjectiveGrids(usable, headword, citation)
        WordKind.Other -> listOfNotNull(nounGrid(usable, citation))
    }.mapNotNull { grid ->
        grid.copy(rows = grid.rows.filter { row -> row.cells.any { it.isNotEmpty() } }).takeIf { it.rows.isNotEmpty() }
    }
    val placed = grids.flatMap { grid -> grid.rows.flatMap { row -> row.cells.flatten() } }.toSet() + headword
    val unlisted = forms.filter { form ->
        val taggings = form.tags.map(::tagWords)
        taggings.isNotEmpty() && taggings.all { tags -> unlisted(tags, kind) }
    }.map { it.form }.toSet()
    val others = forms.filter { it.form !in placed && it.form !in unlisted }.distinctBy { it.form }
        .sortedBy { form -> if (form.tags.any { tagWords(it).forCells() }) 0 else 1 }
    return FormsTable(grids, others)
}

private fun unlisted(tags: Set<String>, kind: WordKind): Boolean = tags.withPronoun() || "latin" in tags ||
    (kind == WordKind.Verb && "participle" in tags && tags.inflected()) ||
    (kind == WordKind.Adjective && tags.any { it in Degrees } && tags.inflected())

/** A noun (and a pronoun, numeral, article…): cases by number, else number alone. */
private fun nounGrid(tagged: List<TaggedForm>, citation: Citation?): FormsGrid? {
    val fallback = citation?.takeUnless { it.ownCells }?.headword
    // The headword, when it fills its own cell, is the singular (Katze, with only Katzen tagged): only beside
    // another number, though (a word without tagged forms has no table).
    val found = Numbers.filter { number -> tagged.any { it.tags.number() == number } }
    val withSingular = fallback != null && found.isNotEmpty() && "singular" !in found
    val numbers = if (withSingular) listOf("singular") + found else found
    val cases = Cases.filter { case -> tagged.any { case in it.tags } }
    val grid = when {
        cases.size >= 2 -> {
            val columns = numbers.ifEmpty { listOf("") }
            val byNumber = { number: String, tags: Set<String> -> number.isEmpty() || tags.number() == number }
            FormsGrid(
                "",
                columns.map { it.title() },
                informalRow(tagged, columns, byNumber) + cases.map { case ->
                    val cells = columns.map { number -> cell(tagged) { case in it && byNumber(number, it) } }
                    FormsRow(case.title(), cells)
                },
            )
        }
        numbers.isNotEmpty() -> FormsGrid(
            "",
            numbers.map { it.title() },
            listOf(
                FormsRow(
                    "",
                    numbers.map { number -> cell(tagged) { it.number() == number && Cases.none(it::contains) } },
                ),
            ),
        )
        else -> return null
    }
    val row = if (cases.size >= 2) grid.rows.indexOfFirst { it.label == "Nominative" } else 0
    return grid.withHeadword(citation, row, numbers.indexOf("singular").coerceAtLeast(0))
}

/** An adjective: its degrees (when it has them), and its positive degree's declension. */
private fun adjectiveGrids(tagged: List<TaggedForm>, headword: String, citation: Citation?): List<FormsGrid> {
    // The degree itself (älter), not its declension (älterer: comparative masculine nominative).
    val degree = { name: String -> cell(tagged) { name in it && !it.inflected() } }
    val degrees = listOf(
        "positive" to listOf(headword),
        "comparative" to degree("comparative"),
        "superlative" to degree("superlative"),
    ).filter { it.second.isNotEmpty() }
    val degreeGrid = if (degrees.size > 1) {
        FormsGrid("", degrees.map { it.first.title() }, listOf(FormsRow("", degrees.map { it.second })))
    } else {
        null
    }
    val positive = tagged.filter { t -> t.tags.none { it in Degrees } && "participle" !in t.tags }
    // German declines strong, weak and mixed: the strong declension (without an article), as grammars give it.
    val base = if (positive.any { "strong" in it.tags }) {
        positive.filter { "strong" in it.tags && "weak" !in it.tags && "mixed" !in it.tags }
    } else {
        positive.filter { "weak" !in it.tags && "mixed" !in it.tags }
    }
    return listOfNotNull(degreeGrid, declensionGrid(base, citation))
}

/** Cases by gender and plural; without cases, genders by number. */
private fun declensionGrid(base: List<TaggedForm>, citation: Citation?): FormsGrid? {
    val cases = Cases.filter { case -> base.any { case in it.tags } }
    val genders = Genders.filter { gender -> base.any { gender in it.tags } }
    val plural = base.any { it.tags.number() == "plural" }
    if (cases.size >= 2) {
        val columns = genders + listOfNotNull("plural".takeIf { plural })
        val matches = { case: String, column: String, tags: Set<String> ->
            val number = tags.number()
            case in tags && if (column == "plural") number == "plural" else column in tags && number != "plural"
        }
        val rows = cases.map { case ->
            FormsRow(case.title(), columns.map { column -> cell(base) { matches(case, column, it) } })
        }
        val byColumn = { column: String, tags: Set<String> ->
            if (column == "plural") tags.number() == "plural" else column in tags && tags.number() != "plural"
        }
        val grid = FormsGrid("", columns.map { it.title() }, informalRow(base, columns, byColumn) + rows)
        return grid.withHeadword(citation, grid.rows.indexOfFirst { it.label == "Nominative" }, 0)
    }
    if (genders.isEmpty()) return null
    // A tagging without a number (nueva: feminine) is singular.
    val numberOf = { tags: Set<String> -> tags.number() ?: "singular" }
    val numbers = Numbers.filter { number ->
        base.any { t -> genders.any(t.tags::contains) && numberOf(t.tags) == number } ||
            (number == "singular" && citation?.ownCells == false)
    }
    val rows = genders.map { gender ->
        FormsRow(gender.title(), numbers.map { number -> cell(base) { gender in it && numberOf(it) == number } })
    }
    return FormsGrid("", numbers.map { it.title() }, rows)
        .withHeadword(citation, genders.indexOf("masculine"), numbers.indexOf("singular"))
}

/** The headword and whether the lexicon gives its own cells. */
internal data class Citation(val headword: String, val ownCells: Boolean)

/**
 * Arabic's informal (pausal) forms, said without a case ending (كِتَاب, كُتُب): a row above the cases. None for a
 * language without them.
 */
private fun informalRow(
    tagged: List<TaggedForm>,
    columns: List<String>,
    inColumn: (String, Set<String>) -> Boolean,
): List<FormsRow> {
    val informal = { tags: Set<String> -> "informal" in tags && Cases.none(tags::contains) }
    if (tagged.none { informal(it.tags) }) return emptyList()
    return listOf(FormsRow("Informal", columns.map { column -> cell(tagged) { informal(it) && inColumn(column, it) } }))
}

/**
 * The headword in its citation cell (a noun's nominative singular, an adjective's masculine singular): there when the
 * cell is empty (Polish nowy, whose lexicon row tags only its accusative), and first in it when the lexicon gives no
 * cells of its own and it is nowhere in the table (French nouveau · nouvel).
 */
internal fun FormsGrid.withHeadword(citation: Citation?, row: Int, column: Int): FormsGrid {
    val target = rows.getOrNull(row)?.cells?.getOrNull(column) ?: return this
    val headword = citation?.headword ?: return this
    val placed = rows.any { r -> r.cells.any { headword in it } }
    val cell = when {
        target.isEmpty() -> listOf(headword)
        !citation.ownCells && !placed -> listOf(headword) + target.take(1)
        else -> return this
    }
    return copy(
        rows = rows.mapIndexed { index, r ->
            if (index != row) r else r.copy(cells = r.cells.mapIndexed { at, old -> if (at == column) cell else old })
        },
    )
}
