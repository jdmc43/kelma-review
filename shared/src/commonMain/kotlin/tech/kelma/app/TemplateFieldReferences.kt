package tech.kelma.app

/**
 * Field references in a template, for renaming and deleting fields the way they read: every `{{…Field}}`
 * form (plain, filtered such as `{{cloze:Field}}` or `{{tts en_US:Field}}`, typed answers, and the
 * `{{#Field}}`/`{{^Field}}`/`{{/Field}}` section markers). Field names are matched exactly, as the renderer
 * looks them up.
 */
internal object TemplateFieldReferences {
    private val Reference = Regex("""\{\{([^{}]*)\}\}""")

    /** The field a reference expression names, or null for `{{FrontSide}}` and other special references. */
    fun fieldOf(expression: String): String? {
        val body = expression.trim().trimStart('#', '^', '/').trim()
        val field = body.substringAfterLast(':').trim()
        return field.takeIf { it.isNotEmpty() && !it.equals("FrontSide", ignoreCase = true) }
    }

    fun uses(template: String, field: String): Boolean =
        Reference.findAll(template).any { fieldOf(it.groupValues[1]) == field }

    /** The fields a template shows or tests, in order of first use. */
    fun fieldsIn(template: String): List<String> =
        Reference.findAll(template).mapNotNull { fieldOf(it.groupValues[1]) }.distinct().toList()

    /** Whether the template has a `{{cloze:…}}` reference (of [field], when given). */
    fun usesCloze(template: String, field: String? = null): Boolean = Reference.findAll(template).any { match ->
        val expression = match.groupValues[1].trim()
        expression.startsWith("cloze:", ignoreCase = true) && (field == null || fieldOf(expression) == field)
    }

    fun rename(template: String, from: String, to: String): String = Reference.replace(template) { match ->
        val expression = match.groupValues[1]
        if (fieldOf(expression) != from) return@replace match.value
        // The name ends the expression (only spaces may follow it).
        val end = expression.trimEnd().length
        "{{${expression.replaceRange(end - from.length, end, to)}}}"
    }

    /**
     * The template as it would render with [field] always empty: its references disappear, `{{#Field}}`
     * sections go with their content, and `{{^Field}}` sections keep their content.
     */
    fun remove(template: String, field: String): String {
        var result = template
        while (true) {
            val opening = Reference.findAll(result).firstOrNull { match ->
                val expression = match.groupValues[1].trim()
                (expression.startsWith('#') || expression.startsWith('^')) && fieldOf(expression) == field
            } ?: break
            val close = sectionClose(result, opening.range.last + 1, opening.groupValues[1].trim().drop(1).trim())
            if (close == null) {
                result = result.removeRange(opening.range)
                continue
            }
            val closeStart = result.lastIndexOf("{{", close - 1)
            val keep = opening.groupValues[1].trim().startsWith('^')
            val content = if (keep) result.substring(opening.range.last + 1, closeStart) else ""
            result = result.substring(0, opening.range.first) + content + result.substring(close)
        }
        return Reference.replace(result) { match -> if (fieldOf(match.groupValues[1]) == field) "" else match.value }
    }
}
