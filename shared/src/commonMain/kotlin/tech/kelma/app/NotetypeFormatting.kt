package tech.kelma.app

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Compiles a note type's [FormattingRule]s into plain template markup and CSS, so they render in Kelma Review,
 * in the web's script-free card frame and in Anki without JavaScript.
 *
 * Every template reference to a target field is wrapped once:
 * `<span class="kelma-fmt kelma-fmt-word" data-kelma-gender="{{text:Gender}}">{{Word}}</span>`, and the CSS gets
 * one generated block with attribute selectors per value (`[data-kelma-gender~="der" i]`): any value works
 * (no class-name rules), case is ignored, an empty field matches nothing, and night mode gets readable colours.
 * Compiling strips the previous output first, so it is idempotent and runs on every note-type save.
 */
object NotetypeFormatting {
    /**
     * [definition] with its templates and CSS regenerated from its stored rules. A definition without stored
     * rules is returned as it is: its markup may come from rules another app dropped, and stays.
     */
    fun compile(definition: JsonObject): JsonObject {
        if (FormattingKey !in definition) return definition
        val fieldNames = definition.formattingFieldNames()
        val names = fieldNames.toSet()
        val rules = definition.formattingRules().filter { it.field in names }
            .map { rule -> rule.copy(targets = rule.targets.filter(names::contains)) }
            .filter { it.targets.isNotEmpty() }
        val slugs = formattingSlugs(fieldNames)
        val sourcesByTarget = fieldNames.associateWith { target ->
            fieldNames.filter { source -> rules.any { it.field == source && target in it.targets } }
        }.filterValues(List<String>::isNotEmpty)
        val templates = (definition["tmpls"] as? JsonArray)?.map { element ->
            val template = element as? JsonObject ?: return@map element
            JsonObject(
                template + listOf("qfmt", "afmt").mapNotNull { side ->
                    val format = (template[side] as? JsonPrimitive)?.content ?: return@mapNotNull null
                    side to JsonPrimitive(wrapTargets(stripWrappers(format), sourcesByTarget, slugs))
                },
            )
        }
        val css = stripCss((definition["css"] as? JsonPrimitive)?.content.orEmpty())
        val block = formattingCss(rules, slugs)
        val compiledCss = when {
            block.isEmpty() -> css
            css.isBlank() -> block
            else -> css.trimEnd() + "\n\n" + block
        }
        return JsonObject(
            definition + listOfNotNull(
                templates?.let { "tmpls" to JsonArray(it) },
                ("css" to JsonPrimitive(compiledCss)).takeIf { definition["css"] != null || block.isNotEmpty() },
            ),
        )
    }

    /** [template] without generated wrappers, as a designer shows it. */
    fun stripWrappers(template: String): String = GeneratedWrapper.replace(template) { it.groupValues[1] }

    /** [css] without the generated block. */
    fun stripCss(css: String): String = GeneratedCss.replace(css, "")

    internal const val CssBegin = "/* kelma-formatting:begin (generated from this note type's Formatting rules; edit the rules, not this block) */"
    internal const val CssEnd = "/* kelma-formatting:end */"

    private val GeneratedWrapper = Regex("""<span class="kelma-fmt(?: [^"]*)?"[^>]*>(\{\{[^{}]+\}\})</span>""")
    private val GeneratedCss = Regex("""\s*/\* kelma-formatting:begin.*?kelma-formatting:end \*/""", RegexOption.DOT_MATCHES_ALL)
}

/**
 * Attribute and class names for each field: lowercase ASCII letters and digits, other runs become `-`; names
 * with none get `field-N`, and repeats get their position appended, so every field has its own.
 */
internal fun formattingSlugs(fieldNames: List<String>): Map<String, String> {
    val seen = mutableSetOf<String>()
    return fieldNames.mapIndexed { index, name ->
        val base = name.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("")
            .replace(DashRun, "-").trim('-').ifEmpty { "field-${index + 1}" }
        val slug = if (seen.add(base)) base else "$base-${index + 1}".also(seen::add)
        name to slug
    }.toMap()
}

private val DashRun = Regex("-+")

/** Wraps every visible reference to a target field (not those inside tags, scripts, styles or comments). */
private fun wrapTargets(template: String, sourcesByTarget: Map<String, List<String>>, slugs: Map<String, String>): String {
    if (sourcesByTarget.isEmpty()) return template
    val output = StringBuilder(template.length + 64)
    var cursor = 0
    while (cursor < template.length) {
        val skipped = skipMarkup(template, cursor)
        if (skipped > cursor) {
            output.append(template, cursor, skipped)
            cursor = skipped
            continue
        }
        if (template.startsWith("{{", cursor)) {
            val end = template.indexOf("}}", cursor + 2)
            if (end > 0) {
                val token = template.substring(cursor, end + 2)
                val target = displayedField(token.substring(2, token.length - 2))
                val sources = target?.let(sourcesByTarget::get)
                output.append(if (target != null && sources != null) wrapper(target, sources, slugs, token) else token)
                cursor = end + 2
                continue
            }
        }
        output.append(template[cursor])
        cursor++
    }
    return output.toString()
}

private fun wrapper(target: String, sources: List<String>, slugs: Map<String, String>, token: String): String {
    val attributes = sources.joinToString("") { source -> " data-kelma-${slugs.getValue(source)}=\"{{text:$source}}\"" }
    return "<span class=\"kelma-fmt kelma-fmt-${slugs.getValue(target)}\"$attributes>$token</span>"
}

/** The field a replacement shows, or null for sections, comments, `type:` answer boxes and spoken `tts` text. */
private fun displayedField(expression: String): String? {
    val trimmed = expression.trim()
    if (trimmed.isEmpty() || trimmed[0] in "#^/!>") return null
    val parts = trimmed.split(':')
    val filters = parts.dropLast(1).map { it.trim().lowercase() }
    if (filters.any { it == "type" || it.startsWith("tts") }) return null
    return parts.last().trim().takeUnless { it.equals("FrontSide", ignoreCase = true) }
}

/** The index after a tag, comment, `<script>` or `<style>` element starting at [index], or [index] if none does. */
private fun skipMarkup(template: String, index: Int): Int {
    if (template[index] != '<' || index + 1 >= template.length) return index
    val next = template[index + 1]
    if (template.startsWith("<!--", index)) return template.indexOf("-->", index + 4).let { if (it < 0) template.length else it + 3 }
    if (!next.isLetter() && next != '/' && next != '!') return index
    var cursor = index + 1
    var quote: Char? = null
    while (cursor < template.length) {
        val char = template[cursor]
        when {
            quote != null -> if (char == quote) quote = null
            char == '"' || char == '\'' -> quote = char
            char == '>' -> break
        }
        cursor++
    }
    val tagEnd = (cursor + 1).coerceAtMost(template.length)
    val name = template.substring(index + 1, tagEnd).takeWhile { it.isLetterOrDigit() }.lowercase()
    if (name == "script" || name == "style") {
        val close = template.indexOf("</$name", tagEnd, ignoreCase = true)
        return if (close < 0) template.length else close
    }
    return tagEnd
}
