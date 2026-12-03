package tech.kelma.app

/** A value a field has in a note type's notes, with how many notes have it. */
internal data class FieldValueCount(val value: String, val count: Int)

private const val MaxSuggestedValueLength = 40
private val DecidingFieldNames = Regex(
    "gender|genus|geschlecht|article|artikel|artículo|género|genre|род|tone|声调|聲調",
    RegexOption.IGNORE_CASE,
)

/** The values field [fieldIndex] takes in notes of [notetypeId], most common first (short values only). */
internal fun fieldValueCounts(collection: SyncedCollection, notetypeId: Long, fieldIndex: Int, limit: Int = 12): List<FieldValueCount> =
    collection.notes.values.asSequence()
        .filter { it.notetypeId == notetypeId }
        .mapNotNull { note -> note.fields.getOrNull(fieldIndex)?.asPlainCardText()?.trim()?.takeIf { it.isNotEmpty() && it.length <= MaxSuggestedValueLength } }
        .groupBy(String::lowercase)
        .map { (_, spellings) -> FieldValueCount(spellings.groupingBy { it }.eachCount().maxBy { it.value }.key, spellings.size) }
        .sortedWith(compareByDescending<FieldValueCount> { it.count }.thenBy { it.value })
        .take(limit)

/**
 * A first rule for a note type, guessed so it often needs no editing: the deciding field is one named like
 * Gender, Article or Tone (else the field with the fewest different values), the first other field is styled
 * with it, and its most common values get the preset colours in order (der blue, die red, das green).
 */
internal fun suggestedRule(notetype: SyncNotetype, collection: SyncedCollection): FormattingRule? {
    val names = notetype.definition.formattingFieldNames()
    if (names.isEmpty()) return null
    val counts = names.indices.associateWith { fieldValueCounts(collection, notetype.notetypeId, it, limit = 50) }
    val source = names.indices.firstOrNull { DecidingFieldNames.containsMatchIn(names[it]) }
        ?: counts.filterValues { it.size in 2..12 }.minByOrNull { (_, values) -> values.size }?.key
        ?: names.lastIndex
    val target = names.indices.firstOrNull { it != source } ?: source
    val rule = FormattingRule(names[source], listOf(names[target], names[source]).distinct())
    // Gender values in their usual order (der, die, das), the others by how common they are.
    val values = counts.getValue(source).take(FieldStylePresets.sequence.size).map(FieldValueCount::value)
        .sortedBy { value -> ConventionalOrder.indexOf(ConventionalColors[value.lowercase()]).let { if (it < 0) Int.MAX_VALUE else it } }
    return values.fold(rule) { draft, value -> draft.withValueRow(value) }
}

private val ConventionalOrder = listOf("blue", "red", "green")

/** Colours learners commonly give grammatical genders: masculine blue, feminine red, neuter green. */
private val ConventionalColors: Map<String, String> = buildMap {
    listOf("der", "m", "masc", "masculine", "maskulinum", "le", "el", "il", "lo", "м", "муж").forEach { put(it, "blue") }
    listOf("die", "f", "fem", "feminine", "femininum", "la", "ж", "жен").forEach { put(it, "red") }
    listOf("das", "n", "neut", "neuter", "neutrum", "с", "ср").forEach { put(it, "green") }
}

/**
 * [this] rule with a row for [value] (none if it already has the value): in its conventional gender colour
 * when that is still free, else the next unused preset colour.
 */
internal fun FormattingRule.withValueRow(value: String): FormattingRule {
    val trimmed = value.trim()
    if (trimmed.isEmpty() || styles.any { row -> row.values.any { it.equals(trimmed, ignoreCase = true) } }) return this
    val used = styles.mapNotNull(FormattingValueStyle::color).toSet()
    val color = ConventionalColors[trimmed.lowercase()]?.takeIf { it !in used }
        ?: FieldStylePresets.sequence.firstOrNull { it !in used && it !in ConventionalColors.values }
        ?: FieldStylePresets.sequence.firstOrNull { it !in used }
        ?: FieldStylePresets.sequence[styles.size % FieldStylePresets.sequence.size]
    return copy(styles = styles + FormattingValueStyle(listOf(trimmed), color = color))
}

/**
 * Notes for the before/after preview: one per value row where possible (der, die, das), so stepping through
 * the preview shows each style, then any other notes of the type.
 */
internal fun formattingPreviewNotes(
    collection: SyncedCollection,
    notetype: SyncNotetype,
    rules: List<FormattingRule>,
    limit: Int = 3,
): List<SyncNote> {
    val notes = collection.notes.values.filter { it.notetypeId == notetype.notetypeId }
    val names = notetype.definition.formattingFieldNames()
    val chosen = LinkedHashSet<SyncNote>()
    rules.forEach { rule ->
        val index = names.indexOf(rule.field)
        rule.styles.forEach { row ->
            notes.firstOrNull { note ->
                val value = note.fields.getOrNull(index)?.asPlainCardText()?.trim().orEmpty()
                row.values.any { matchesValue(rule.match, value, it) }
            }?.let(chosen::add)
        }
    }
    notes.sortedByDescending { note -> note.fields.count(String::isNotBlank) }.forEach { if (chosen.size < limit) chosen += it }
    return chosen.take(limit)
}

/** The same comparison the generated CSS makes (ASCII case ignored; any case for other scripts). */
internal fun matchesValue(match: FormattingMatch, fieldText: String, value: String): Boolean {
    val field = fieldText.lowercase()
    val wanted = value.trim().lowercase()
    if (wanted.isEmpty()) return false
    return when {
        match == FormattingMatch.Is && wanted.any(Char::isWhitespace) -> field == wanted
        match == FormattingMatch.Is -> field.split(Regex("\\s+")).contains(wanted)
        wanted.last().isLetterOrDigit() -> field == wanted || field.startsWith("$wanted ") || field.startsWith("$wanted\u00a0")
        else -> field.startsWith(wanted)
    }
}

/** The note type after saving [rules]: stored and compiled into its templates and CSS. */
internal fun SyncNotetype.withCompiledFormatting(rules: List<FormattingRule>): SyncNotetype =
    copy(definition = NotetypeFormatting.compile(definition.withFormattingRules(rules)))
