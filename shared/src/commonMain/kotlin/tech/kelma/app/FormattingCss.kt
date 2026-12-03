package tech.kelma.app

/**
 * The generated CSS block for [rules]: one rule per value row with attribute selectors on the wrappers
 * [NotetypeFormatting] puts around target fields, and night-mode colours for dark cards (`.nightMode` as in
 * Anki and Kelma, `.night_mode` for older Anki versions). Empty when no row has a style.
 */
internal fun formattingCss(rules: List<FormattingRule>, slugs: Map<String, String>): String {
    val lines = rules.flatMap { rule ->
        val rows = rule.styles.flatMap { style -> styleRules(rule, style, slugs) }
        if (rows.isEmpty()) emptyList() else listOf("/* ${rule.field} → ${rule.targets.joinToString(", ")} */") + rows
    }
    if (lines.isEmpty()) return ""
    return (listOf(NotetypeFormatting.CssBegin) + lines + NotetypeFormatting.CssEnd).joinToString("\n")
}

private fun styleRules(rule: FormattingRule, style: FormattingValueStyle, slugs: Map<String, String>): List<String> {
    val source = slugs[rule.field] ?: return emptyList()
    val selectors = rule.targets.mapNotNull(slugs::get).flatMap { target ->
        style.values.flatMap { value -> valueSelectors(rule.match, value) }.map { ".kelma-fmt-$target[data-kelma-$source$it]" }
    }.distinct()
    if (selectors.isEmpty()) return emptyList()
    val text = FieldStylePresets.textCss(style.color)
    val highlight = FieldStylePresets.highlightCss(style.highlight)
    val light = listOfNotNull(
        text?.let { "color: ${it.light}" },
        highlight?.let { "background-color: ${it.light}; border-radius: .2em" },
        "font-weight: bold".takeIf { style.bold },
        "font-style: italic".takeIf { style.italic },
        "text-decoration: underline".takeIf { style.underline },
    )
    val dark = listOfNotNull(text?.let { "color: ${it.dark}" }, highlight?.let { "background-color: ${it.dark}" })
    if (light.isEmpty()) return emptyList()
    val night = selectors.flatMap { listOf(".nightMode $it", ".night_mode $it") }
    return listOfNotNull(
        "${selectors.joinToString(", ")} { ${light.joinToString("; ")}; }",
        "${night.joinToString(", ")} { ${dark.joinToString("; ")}; }".takeIf { dark.isNotEmpty() },
    )
}

/**
 * Attribute conditions for one value. `i` ignores ASCII case; other scripts also get their lower, upper and
 * capitalised spellings. "is" matches the whole field, or one word of it for single-word values (also before a
 * no-break space, which `~=` does not split on); "starts with"
 * matches a first word (or, for values ending in punctuation such as `l'` or `al-`, a plain prefix).
 */
internal fun valueSelectors(match: FormattingMatch, value: String): List<String> =
    caseVariants(value).flatMap { variant ->
        when {
            match == FormattingMatch.Is && variant.any(Char::isWhitespace) -> listOf("=${cssString(variant)} i")
            // A word followed by a no-break space (editors often leave "das&nbsp;") is still that word.
            match == FormattingMatch.Is -> listOf("~=${cssString(variant)} i", "^=${cssString("$variant\u00a0")} i")
            variant.last().isLetterOrDigit() -> listOf(
                "=${cssString(variant)} i",
                "^=${cssString("$variant ")} i",
                "^=${cssString("$variant\u00a0")} i",
            )
            else -> listOf("^=${cssString(variant)} i")
        }
    }

private fun caseVariants(value: String): List<String> =
    listOf(value, value.lowercase(), value.uppercase(), value.lowercase().replaceFirstChar(Char::uppercaseChar))
        .distinctBy { variant -> variant.map { if (it in 'A'..'Z') it.lowercaseChar() else it }.joinToString("") }

/** A double-quoted CSS string: quotes and backslashes escaped, `<` and control characters as hex escapes. */
internal fun cssString(value: String): String = buildString {
    append('"')
    value.forEach { char ->
        when {
            char == '"' || char == '\\' -> append('\\').append(char)
            char == '<' || char.code < 0x20 || char.code == 0x7f || char == '\u00a0' ->
                append('\\').append(char.code.toString(16)).append(' ')
            else -> append(char)
        }
    }
    append('"')
}
