package tech.kelma.app.words

// A verb's tables (formsTable): its persons by its main tenses, a past by gender where persons don't mark it,
// and its non-finite forms.

private const val MaximumTenseColumns = 4

// The genders a verb's persons can differ by: Arabic's; Polish's past (and its plural's: virile, men; nonvirile).
private val VerbGenders = listOf("masculine", "feminine", "neuter", "virile", "nonvirile")
private val GenderLabels = mapOf(
    "masculine" to "m.", "feminine" to "f.", "neuter" to "n.", "virile" to "vir.", "nonvirile" to "nonvir.",
)

/** A tagging's gender (Polish tags a virile plural "masculine personal" too). */
private fun genderOf(tags: Set<String>): String? = when {
    "virile" in tags || ("personal" in tags && "masculine" in tags && tags.number() == "plural") -> "virile"
    else -> VerbGenders.firstOrNull { it in tags }
}

// Tenses in the order a grammar gives them (a column's place); the first one a tagging has is its tense.
private val Tenses = listOf(
    "present", "non-past", "preterite", "past", "imperfect", "future", "imperative", "conditional", "perfect",
    "pluperfect",
)
private val Moods = listOf("subjunctive-i", "subjunctive-ii", "subjunctive", "jussive")
private val MoodNames = mapOf("subjunctive-i" to "subjunctive I", "subjunctive-ii" to "subjunctive II")
private val NonFinite = listOf("infinitive", "participle", "gerund", "supine")
private val Voices = listOf("active", "passive", "adjectival", "adverbial")
private val NonFiniteTimes = listOf("present", "contemporary", "past", "anterior", "perfect", "future", "aorist")

/** A verb's tables; [fallback]: the headword, when the lexicon doesn't give its own cells (its infinitive). */
internal fun verbGrids(tagged: List<TaggedForm>, fallback: String?): List<FormsGrid> =
    listOfNotNull(personGrid(tagged), genderedPastGrid(tagged), nonFiniteGrid(tagged, fallback))

/**
 * A finite form's column: its tense, with "historic" (French passé simple, Italian passato remoto), its mood
 * (present subjunctive, Arabic's jussive) and passive voice; null for a form without tense or mood.
 */
private fun columnOf(tags: Set<String>): String? {
    val tense = Tenses.firstOrNull { it in tags }
    val mood = Moods.firstOrNull { it in tags }
    if (tense == null && mood == null) return null
    val historic = "historic".takeIf { it in tags }
    return listOfNotNull(tense, historic, mood, "passive".takeIf { it in tags }).joinToString(" ")
}

/** A column's place: the indicative's tenses first, in a grammar's order, then the moods, then the passive. */
private fun columnRank(column: String): Int {
    val words = column.split(' ')
    val tense = Tenses.indexOf(words.first()).coerceAtLeast(0)
    val mood = Moods.indexOfFirst { it in words }
    val historic = if ("historic" in words) 5 else 0
    val moodRank = if (mood >= 0) 20 + mood else 0
    return tense + historic + moodRank + if ("passive" in words) 100 else 0
}

private fun columnTitle(column: String): String {
    val words = column.split(' ')
    val tense = words.first().takeIf { it in Tenses }
    val rest = words.filter { it != tense }.map { MoodNames[it] ?: it }
    // Past historic, Present subjunctive, Subjunctive I, Past passive.
    return (listOfNotNull(tense) + rest).joinToString(" ").title()
}

/** Persons (number; gender where forms differ by it: Arabic كَتَبَ, كَتَبَتْ) by the main tenses. */
private fun personGrid(tagged: List<TaggedForm>): FormsGrid? {
    val finite = tagged.filter { t ->
        t.tags.any { it in Persons } && "participle" !in t.tags && columnOf(t.tags) != null
    }
    val counts = finite.groupingBy { columnOf(it.tags).orEmpty() }.eachCount()
    val columns = counts.filterValues { it >= 2 }.keys.sortedBy(::columnRank).take(MaximumTenseColumns)
    if (columns.isEmpty()) return null
    val numbers = Numbers.filter { number -> finite.any { it.tags.number() == number } }
    // A grammar's order: the singular's persons, then the dual's and the plural's.
    val rows = numbers.flatMap { number ->
        Persons.flatMap { person ->
            val here = finite.filter { person in it.tags && it.tags.number() == number }
            // A form without gender (Polish czytam) belongs to every gender's row.
            val cells = { gender: String? ->
                columns.map { column ->
                    cell(here) { tags ->
                        val own = genderOf(tags)
                        columnOf(tags) == column && (gender == null || own == null || own == gender)
                    }
                }
            }
            val label = "${person.substringBefore('-').ordinal()} ${number.abbreviated()}"
            val genders = VerbGenders.filter { gender -> here.any { genderOf(it.tags) == gender } }
            val byGender = genders.map { it to cells(it) }
            // Split where two genders both have a form and they differ (Arabic كَتَبَ, كَتَبَتْ; not كَتَبْتُ, 1st).
            val clash = { one: List<List<String>>, other: List<List<String>> ->
                one.zip(other).any { (a, b) -> a.isNotEmpty() && b.isNotEmpty() && a != b }
            }
            val differ = byGender.any { (_, one) -> byGender.any { (_, other) -> clash(one, other) } }
            if (differ) {
                byGender.map { (gender, row) -> FormsRow("$label ${GenderLabels.getValue(gender)}", row) }
            } else {
                listOf(FormsRow(label, cells(null)))
            }
        }
    }
    return FormsGrid("", columns.map(::columnTitle), rows)
}

private fun String.ordinal(): String = when (this) {
    "first" -> "1st"
    "second" -> "2nd"
    else -> "3rd"
}

private fun String.abbreviated(): String = when (this) {
    "singular" -> "sg."
    "dual" -> "du."
    else -> "pl."
}

/** A past that agrees in gender, not person (Russian читал, читала…); none when persons show it (Polish). */
private fun genderedPastGrid(tagged: List<TaggedForm>): FormsGrid? {
    if (tagged.any { t -> "past" in t.tags && t.tags.any { it in Persons } }) return null
    val past = tagged.filter { t ->
        "past" in t.tags && t.tags.none { it in Persons } && "participle" !in t.tags &&
            (t.tags.any { it in Genders } || t.tags.number() == "plural")
    }
    if (past.size < 2) return null
    val columns = Genders.filter { gender -> past.any { gender in it.tags && it.tags.number() != "plural" } } +
        listOfNotNull("plural".takeIf { past.any { it.tags.number() == "plural" } })
    val row = FormsRow(
        "",
        columns.map { column ->
            cell(past) { if (column == "plural") it.number() == "plural" else column in it && it.number() != "plural" }
        },
    )
    return FormsGrid("Past", columns.map { it.title() }, listOf(row))
}

/** The infinitive, participles and gerund, each its own row (Active present participle: чита́ющий). */
private fun nonFiniteGrid(tagged: List<TaggedForm>, fallback: String?): FormsGrid? {
    val plain = tagged.filter { t ->
        t.tags.any { it in NonFinite } && t.tags.none { it in Persons || it in Cases || it in Genders || it in Numbers }
    }
    val labelOf = { tags: Set<String> ->
        val voice = Voices.firstOrNull { it in tags }
        val time = NonFiniteTimes.firstOrNull { it in tags }
        listOfNotNull(voice, time, NonFinite.first { it in tags }).joinToString(" ").title()
    }
    // Infinitive, participles (active, passive, adverbial; present, then past), gerund, supine.
    val labels = plain.map { labelOf(it.tags) }.distinct().sortedWith(
        compareBy<String>(
            { label -> NonFinite.indexOfFirst { label.lowercase().endsWith(it) } },
            { label -> Voices.indexOfFirst { label.lowercase().startsWith(it) } },
            { label -> NonFiniteTimes.indexOfFirst { it in label.lowercase().split(' ') } },
        ),
    )
    // Each form once, in its first row (Polish czytając: adjectival and adverbial).
    val shown = mutableSetOf<String>()
    val rows = labels.mapNotNull { label ->
        val forms = cell(plain) { labelOf(it) == label }.filter(shown::add)
        FormsRow(label, listOf(forms)).takeIf { forms.isNotEmpty() }
    }
    // The headword is the infinitive (first, when the lexicon spells it otherwise: Italian parlàre).
    val infinitive = rows.firstOrNull { it.label == "Infinitive" }
    val withInfinitive = when {
        fallback == null -> rows
        infinitive == null -> listOf(FormsRow("Infinitive", listOf(listOf(fallback)))) + rows
        fallback in infinitive.cells.single() -> rows
        else -> rows.map { row ->
            val first = listOf(fallback) + row.cells.single().take(1)
            if (row !== infinitive) row else FormsRow("Infinitive", listOf(first))
        }
    }
    return FormsGrid("", emptyList(), withInfinitive).takeIf { withInfinitive.isNotEmpty() }
}
