package tech.kelma.app

/**
 * Splits a template into top-level pieces and recognises the ones the designer can edit: a field (bare, or
 * alone in a `div`/`p`/`span`/heading, optionally inside its own `{{#Field}}…{{/Field}}`), fixed text alone in
 * such an element, `{{type:…}}`, `{{FrontSide}}` and `<hr>`. Everything else, and anything between, becomes
 * a [CustomBlock]. Pieces are contiguous slices of the template, so [CardLayout.html] reproduces it exactly.
 */
internal class CardLayoutParser(private val template: String) {
    private var position = 0

    fun parse(): CardLayout {
        val blocks = mutableListOf<DesignBlock>()
        while (true) {
            val lead = readGap()
            if (position >= template.length) return CardLayout(blocks.mergedCustom(), lead)
            val start = position
            position = segmentEnd(start)
            blocks += recognise(template.substring(start, position), lead)
        }
    }

    /** Whitespace and line breaks between blocks. */
    private fun readGap(): String {
        val start = position
        while (position < template.length) {
            val lineBreak = LineBreak.matchAt(template, position)
            when {
                template[position].isWhitespace() -> position++
                lineBreak != null -> position = lineBreak.range.last + 1
                else -> break
            }
        }
        return template.substring(start, position)
    }

    private fun segmentEnd(start: Int): Int = when {
        template.startsWith("{{", start) -> mustacheSegmentEnd(start)
        template.startsWith("<!--", start) -> template.indexOf("-->", start + 4).let { if (it < 0) template.length else it + 3 }
        template.startsWith("</", start) -> tagEnd(template, start + 2) ?: textEnd(start + 1)
        template.startsWith("<", start) && template.getOrNull(start + 1)?.isLetter() == true -> elementEnd(start)
        else -> textEnd(start + 1)
    }

    private fun mustacheSegmentEnd(start: Int): Int {
        val close = template.indexOf("}}", start + 2)
        if (close < 0) return template.length
        val expression = template.substring(start + 2, close).trim()
        if (expression.startsWith('#') || expression.startsWith('^')) {
            sectionClose(template, close + 2, expression.drop(1).trim())?.let { return it }
        }
        return close + 2
    }

    private fun elementEnd(start: Int): Int {
        val open = parseOpenTag(template, start) ?: return textEnd(start + 1)
        return when {
            open.selfClosing || open.name in VoidTags -> open.end
            open.name in RawTextTags -> rawElementEnd(template, open)
            else -> closingTagEnd(template, open) ?: open.end
        }
    }

    /** Plain text runs to the next tag or template reference. */
    private fun textEnd(from: Int): Int {
        var index = from
        while (index < template.length) {
            if (template.startsWith("{{", index)) return index
            if (template[index] == '<' && template.getOrNull(index + 1)?.let { it.isLetter() || it == '/' || it == '!' } == true) {
                return index
            }
            index++
        }
        return index
    }

    private fun recognise(segment: String, lead: String): DesignBlock =
        recogniseBlock(segment)?.withSource(segment, lead) ?: CustomBlock(segment, lead)

    private fun List<DesignBlock>.mergedCustom(): List<DesignBlock> = fold(mutableListOf()) { merged, block ->
        val previous = merged.lastOrNull()
        if (block is CustomBlock && previous is CustomBlock) {
            merged[merged.lastIndex] = previous.copy(markup = previous.markup + block.lead + block.markup)
        } else {
            merged += block
        }
        merged
    }

    companion object {
        private val LineBreak = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
        internal val VoidTags = setOf(
            "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr",
        )
        internal val RawTextTags = setOf("script", "style", "textarea", "title")
        private val WrapperTags = setOf("div", "p", "span", "center", "h1", "h2", "h3", "h4", "h5", "h6")
        private val SingleReference = Regex("""^\{\{([^{}]+)\}\}$""")

        /** The designer block a top-level piece is, or null when it is custom markup. */
        internal fun recogniseBlock(segment: String): DesignBlock? = when {
            segment.startsWith("{{") -> recogniseReference(segment)
            segment.startsWith("<") -> recogniseElement(segment)
            else -> null
        }

        private fun recogniseReference(segment: String): DesignBlock? {
            val expression = SingleReference.matchEntire(segment)?.groupValues?.get(1)?.trim()
            if (expression != null) return referenceBlock(expression)
            // {{#Condition}}<one field block>{{/Condition}}
            val close = segment.indexOf("}}")
            val opening = segment.substring(2, close).trim()
            if (!opening.startsWith('#')) return null
            val condition = opening.drop(1).trim()
            val closing = segment.lastIndexOf("{{")
            val inner = segment.substring(close + 2, closing).trim()
            val block = recogniseBlock(inner) as? FieldBlock ?: return null
            return block.takeIf { it.onlyWhen == null && condition.isNotEmpty() && ':' !in condition }?.copy(onlyWhen = condition)
        }

        /**
         * The field reference inside a formatting rule's `<span class="kelma-fmt …">` (FieldFormatting.kt
         * compiles rules into such spans and re-applies them on every save), so a rule-coloured field is
         * still its own block.
         */
        private fun formattingRuleContent(html: String): String? {
            val open = parseOpenTag(html, 0)?.takeIf { it.name == "span" } ?: return null
            val classes = open.attributes.firstOrNull { it.name.equals("class", ignoreCase = true) }?.value.orEmpty()
            if ("kelma-fmt" !in classes.split(' ') || !html.endsWith("</span>", ignoreCase = true)) return null
            val inner = html.substring(open.end, html.length - "</span>".length).trim()
            return inner.takeIf { SingleReference.matches(it) }
        }

        private fun referenceBlock(expression: String): DesignBlock? {
            val marker = expression.firstOrNull()
            return when {
                marker == '#' || marker == '^' || marker == '/' || marker == '!' -> null
                expression.equals("FrontSide", ignoreCase = true) -> FrontSideBlock()
                expression.startsWith("type:", ignoreCase = true) -> {
                    val rest = expression.substring(5)
                    val mode = listOf("nc:", "cloze:").firstOrNull { rest.startsWith(it, ignoreCase = true) }
                    TypeAnswerBlock(rest.substring(mode?.length ?: 0).trim(), mode.orEmpty())
                }
                else -> {
                    val colon = expression.lastIndexOf(':')
                    FieldBlock(expression.substring(colon + 1).trim(), expression.substring(0, colon + 1))
                        .takeIf { it.field.isNotEmpty() }
                }
            }
        }

        private fun recogniseElement(segment: String): DesignBlock? {
            formattingRuleContent(segment)?.let { return recogniseBlock(it) }
            val open = parseOpenTag(segment, 0) ?: return null
            if (open.name == "hr") {
                val id = open.attributes.singleOrNull()?.takeIf { it.name.equals("id", ignoreCase = true) }
                return when {
                    open.attributes.isEmpty() -> DividerBlock(answer = false)
                    id?.value.equals("answer", ignoreCase = true) -> DividerBlock(answer = true)
                    else -> null
                }
            }
            if (open.name !in WrapperTags || open.selfClosing || !segment.endsWith("</${open.name}>", ignoreCase = true)) return null
            val inner = segment.substring(open.end, segment.length - open.name.length - 3)
            val styleValue = open.attributes.filter { it.name.equals("style", ignoreCase = true) }
            if (styleValue.size > 1) return null
            val style = BlockStyle.parse(styleValue.firstOrNull()?.value.orEmpty())
            val wrapper = BlockWrapper(open.name, open.attributes.filterNot { it.name.equals("style", ignoreCase = true) })
            val trimmed = inner.trim().let { formattingRuleContent(it) ?: it }
            val reference = SingleReference.matchEntire(trimmed)?.groupValues?.get(1)?.trim()
            return when {
                reference != null -> (referenceBlock(reference) as? FieldBlock)?.copy(style = style, wrapper = wrapper)
                trimmed.isNotEmpty() && '<' !in trimmed && '>' !in trimmed && "{{" !in trimmed && "}}" !in trimmed ->
                    TextBlock(decodeHtmlText(trimmed), style, wrapper)
                else -> null
            }
        }
    }
}

private fun DesignBlock.withSource(source: String, lead: String): DesignBlock = when (this) {
    is FieldBlock -> copy(source = source, lead = lead)
    is TextBlock -> copy(source = source, lead = lead)
    is TypeAnswerBlock -> copy(source = source, lead = lead)
    is FrontSideBlock -> copy(source = source, lead = lead)
    is DividerBlock -> copy(source = source, lead = lead)
    is CustomBlock -> copy(markup = source, lead = lead)
}

/** An opening tag: lower-case name, attributes, and the index just after its `>`. */
internal data class OpenTag(val name: String, val attributes: List<HtmlAttribute>, val end: Int, val selfClosing: Boolean)

internal fun parseOpenTag(html: String, start: Int): OpenTag? {
    if (html.getOrNull(start) != '<') return null
    var index = start + 1
    val nameStart = index
    while (index < html.length && (html[index].isLetterOrDigit() || html[index] == '-')) index++
    if (index == nameStart) return null
    val name = html.substring(nameStart, index).lowercase()
    val attributes = mutableListOf<HtmlAttribute>()
    while (index < html.length) {
        while (index < html.length && html[index].isWhitespace()) index++
        when {
            index >= html.length -> return null
            html[index] == '>' -> return OpenTag(name, attributes, index + 1, selfClosing = false)
            html.startsWith("/>", index) -> return OpenTag(name, attributes, index + 2, selfClosing = true)
            html[index] == '/' -> index++
            else -> {
                val attributeStart = index
                while (index < html.length && !html[index].isWhitespace() && html[index] !in "=>/") index++
                val attributeName = html.substring(attributeStart, index)
                while (index < html.length && html[index].isWhitespace()) index++
                if (index < html.length && html[index] == '=') {
                    index++
                    while (index < html.length && html[index].isWhitespace()) index++
                    val quote = html.getOrNull(index)?.takeIf { it == '"' || it == '\'' }
                    val valueStart = if (quote != null) index + 1 else index
                    index = if (quote != null) {
                        html.indexOf(quote, valueStart).takeIf { it >= 0 } ?: return null
                    } else {
                        var end = valueStart
                        while (end < html.length && !html[end].isWhitespace() && html[end] != '>') end++
                        end
                    }
                    attributes += HtmlAttribute(attributeName, decodeHtmlText(html.substring(valueStart, index)))
                    if (quote != null) index++
                } else if (attributeName.isNotEmpty()) {
                    attributes += HtmlAttribute(attributeName, null)
                } else {
                    index++
                }
            }
        }
    }
    return null
}

/** The index after the `>` of a tag whose name starts at [nameStart], or null when it never closes. */
internal fun tagEnd(html: String, nameStart: Int): Int? = html.indexOf('>', nameStart).takeIf { it >= 0 }?.plus(1)

private fun rawElementEnd(html: String, open: OpenTag): Int {
    val close = html.indexOf("</${open.name}", open.end, ignoreCase = true)
    if (close < 0) return html.length
    return tagEnd(html, close + 2) ?: html.length
}

/** The end of the element opened by [open], counting nested elements of the same name. */
internal fun closingTagEnd(html: String, open: OpenTag): Int? {
    var depth = 1
    var index = open.end
    while (index < html.length) {
        val next = html.indexOf('<', index)
        if (next < 0) return null
        when {
            html.startsWith("<!--", next) -> index = html.indexOf("-->", next + 4).takeIf { it >= 0 }?.plus(3) ?: return null
            html.startsWith("</", next) -> {
                val end = tagEnd(html, next + 2) ?: return null
                val name = html.substring(next + 2, end - 1).trim().lowercase()
                if (name == open.name && --depth == 0) return end
                index = end
            }
            else -> {
                val nested = parseOpenTag(html, next)
                index = when {
                    nested == null -> next + 1
                    nested.name in CardLayoutParser.RawTextTags -> rawElementEnd(html, nested)
                    else -> {
                        if (nested.name == open.name && !nested.selfClosing) depth++
                        nested.end
                    }
                }
            }
        }
    }
    return null
}

/** The index after the `{{/name}}` closing a section whose content starts at [from]; nested sections count. */
internal fun sectionClose(template: String, from: Int, name: String): Int? {
    val open = mutableListOf(name)
    var index = from
    while (index < template.length) {
        val start = template.indexOf("{{", index)
        if (start < 0) return null
        val end = template.indexOf("}}", start + 2)
        if (end < 0) return null
        val expression = template.substring(start + 2, end).trim()
        when {
            expression.startsWith('#') || expression.startsWith('^') -> open += expression.drop(1).trim()
            expression.startsWith('/') -> {
                if (!expression.drop(1).trim().equals(open.last(), ignoreCase = true)) return null
                open.removeAt(open.lastIndex)
                if (open.isEmpty()) return end + 2
            }
        }
        index = end + 2
    }
    return null
}

private val Entities = mapOf("&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&nbsp;" to "\u00A0")
private val EntityPattern = Regex("""&(?:amp|lt|gt|quot|#39|nbsp);""")

internal fun decodeHtmlText(value: String): String = EntityPattern.replace(value) { Entities.getValue(it.value) }
