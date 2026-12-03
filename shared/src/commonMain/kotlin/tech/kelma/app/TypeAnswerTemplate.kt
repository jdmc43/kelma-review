package tech.kelma.app

/** A card's typed answer (`{{type:Field}}`, `{{type:nc:Field}}`, `{{type:cloze:Field}}`): what to type. */
data class TypeAnswerPrompt(
    /** The field the answer comes from, as the template names it. */
    val field: String,
    /** The expected answer as plain text; for `type:cloze:` the card's cloze answers, joined with ", ". */
    val expected: String,
    /** `type:nc:` compares without diacritics. */
    val ignoreDiacritics: Boolean = false,
)

/**
 * Typed-answer templates. The answer box is reviewer UI below the card, so it keeps the reviewer's keyboard
 * handling and also works in script-free card frames. The card keeps [Marker] where the template asks for
 * the box: invisible on the question, and on the answer the place for the comparison.
 */
internal object TypeAnswerTemplate {
    const val Marker = "<!--kelma-typeans-->"

    fun isExpression(expression: String): Boolean = expression.startsWith("type:", ignoreCase = true)

    /** The question's first typed-answer field, or null without one or when there is nothing to type. */
    fun prompt(questionFormat: String, fields: Map<String, String>, cardOrdinal: Int): TypeAnswerPrompt? {
        val expression = TemplateField.findAll(questionFormat)
            .map { it.groupValues[1].trim() }
            .firstOrNull(::isExpression)
            ?: return null
        val parts = expression.substringAfter(':').split(':').map(String::trim)
        val field = parts.last()
        val modifiers = parts.dropLast(1).map(String::lowercase).toSet()
        val source = fields[field] ?: return null
        val expected = typeAnswerText(if ("cloze" in modifiers) clozeAnswers(source, cardOrdinal + 1) else source)
        return expected.takeIf(String::isNotEmpty)?.let { TypeAnswerPrompt(field, it, "nc" in modifiers) }
    }

    /**
     * The answer shows one comparison, at the last marker. When that marker comes from the question (a
     * `{{FrontSide}}` above the answer rule), the rule moves before it, so the comparison is part of the answer.
     */
    fun placeComparison(fullAnswer: String): String {
        val last = fullAnswer.lastIndexOf(Marker)
        if (last < 0) return fullAnswer
        val single = fullAnswer.substring(0, last).replace(Marker, "") + fullAnswer.substring(last)
        val marker = single.indexOf(Marker)
        val divider = AnswerDivider.find(single, marker) ?: return single
        return single.substring(0, marker) + divider.value + single.substring(marker, divider.range.first) +
            single.substring(divider.range.last + 1)
    }

    /** [fullAnswer] with the comparison of [typed] against [prompt] in place of the marker. */
    fun answerWithComparison(fullAnswer: String, prompt: TypeAnswerPrompt, typed: String): String =
        fullAnswer.replace(Marker, TypeAnswerComparison.html(prompt.expected, typed, prompt.ignoreDiacritics))

    private fun clozeAnswers(text: String, target: Int): String = ClozeToken.findAll(text)
        .filter { it.groupValues[1].toIntOrNull() == target }
        .joinToString(", ") { it.groupValues[2] }

    private val TemplateField = Regex("""\{\{\s*([^{}]+?)\s*\}\}""")
}
