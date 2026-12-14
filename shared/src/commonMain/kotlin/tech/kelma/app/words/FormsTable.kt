package tech.kelma.app.words

/**
 * A lemma's forms as a table, from their grammatical tags: a noun's cases by number (Nominative × Singular,
 * Plural), a verb's persons by tense; forms that fit nowhere are listed apart ([others]).
 */
internal data class FormsTable(
    val columns: List<String>,
    val rows: List<FormsRow>,
    val others: List<LemmaForm>,
) {
    val isEmpty: Boolean get() = rows.isEmpty() && others.isEmpty()
}

internal data class FormsRow(val label: String, val cells: List<List<String>>)

private val Numbers = listOf("singular", "dual", "plural")
private val Cases = listOf("nominative", "accusative", "genitive", "dative", "instrumental", "prepositional", "locative", "vocative")
private val Persons = listOf("first-person", "second-person", "third-person")
private val Tenses = listOf("present", "preterite", "past", "imperfect", "perfect", "pluperfect", "future", "conditional", "imperative")
private val Moods = listOf("subjunctive", "indicative")
private const val MaximumTenseColumns = 4

private fun String.title(): String = replaceFirstChar { it.uppercase() }
private fun tagWords(tags: String): Set<String> = tags.split(' ').filter { it.isNotBlank() }.toSet()

internal fun formsTable(forms: List<LemmaForm>): FormsTable {
    val tagged = forms.flatMap { form -> form.tags.map { form.form to tagWords(it) } }
    val nounLike = tagged.filter { (_, tags) -> tags.any { it in Cases } && tags.none { it in Persons } }
    val table = when {
        nounLike.size >= 2 -> caseTable(nounLike)
        tagged.count { (_, tags) -> tags.any { it in Persons } } >= 3 -> personTable(tagged)
        tagged.count { (_, tags) -> tags.any { it in Numbers } } >= 1 -> numberTable(tagged)
        else -> null
    }
    val placed = table?.rows?.flatMap { row -> row.cells.flatten() }.orEmpty().toSet()
    val others = forms.filter { it.form !in placed }.distinctBy { it.form }
    return FormsTable(table?.columns.orEmpty(), table?.rows.orEmpty(), others)
}

/** Cases by number (articles, states and declensions aside: the plain form of each cell first). */
private fun caseTable(tagged: List<Pair<String, Set<String>>>): FormsTable {
    val numbers = Numbers.filter { number -> tagged.any { number in it.second } }.ifEmpty { listOf("") }
    val cases = Cases.filter { case -> tagged.any { case in it.second } }
    val rows = cases.map { case ->
        FormsRow(case.title(), numbers.map { number -> cell(tagged) { case in it && (number.isEmpty() || number in it) } })
    }.filter { row -> row.cells.any { it.isNotEmpty() } }
    return FormsTable(numbers.map { it.title() }, rows, emptyList())
}

/** Persons by tense (the most frequent tenses), e.g. a verb's present and past. */
private fun personTable(tagged: List<Pair<String, Set<String>>>): FormsTable {
    val tenseOf = { tags: Set<String> ->
        val tense = Tenses.firstOrNull { it in tags } ?: ""
        val mood = Moods.firstOrNull { it in tags && it != "indicative" }
        listOfNotNull(tense.ifEmpty { null }, mood).joinToString(" ")
    }
    val withPerson = tagged.filter { (_, tags) -> tags.any { it in Persons } }
    val tenses = withPerson.groupingBy { tenseOf(it.second) }.eachCount().filterKeys { it.isNotEmpty() }
        .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { Tenses.indexOf(it.key.substringBefore(' ')) })
        .take(MaximumTenseColumns).map { it.key }
        .sortedBy { Tenses.indexOf(it.substringBefore(' ')).let { index -> if (index < 0) Tenses.size else index } }
    val people = Persons.flatMap { person -> listOf("singular", "plural").map { person to it } }
    val rows = people.map { (person, number) ->
        FormsRow(
            "${person.substringBefore('-').let { mapOf("first" to "1st", "second" to "2nd", "third" to "3rd")[it] }} ${if (number == "singular") "sg." else "pl."}",
            tenses.map { tense -> cell(withPerson) { person in it && number in it && tenseOf(it) == tense } },
        )
    }.filter { row -> row.cells.any { it.isNotEmpty() } }
    return FormsTable(tenses.map { it.title() }, rows, emptyList())
}

/** Only number (singular, plural): one row. */
private fun numberTable(tagged: List<Pair<String, Set<String>>>): FormsTable {
    val numbers = Numbers.filter { number -> tagged.any { number in it.second } }
    val row = FormsRow("", numbers.map { number -> cell(tagged) { number in it && it.none { tag -> tag in Persons } } })
    return FormsTable(numbers.map { it.title() }, listOf(row), emptyList())
}

/** A cell's forms: those whose tags match, the plainest tagging first, at most two. */
private fun cell(tagged: List<Pair<String, Set<String>>>, matches: (Set<String>) -> Boolean): List<String> =
    tagged.filter { matches(it.second) }.sortedBy { it.second.size }.map { it.first }.distinct().take(2)
