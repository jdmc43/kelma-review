package tech.kelma.app

/**
 * The look of one designer block, written as the block's inline `style`. Declarations the designer has no
 * button for stay in [other], in their original order, so editing a block never drops someone's CSS.
 */
data class BlockStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    /** A CSS font size; the designer's buttons use [BlockSize] values. */
    val fontSize: String? = null,
    /** A CSS colour; the designer's buttons use [CardPalette] colours. */
    val colour: String? = null,
    val align: BlockAlign? = null,
    val other: List<Pair<String, String>> = emptyList(),
) {
    val isPlain: Boolean get() = this == BlockStyle()

    /** The `style` attribute's value, or "" when the block has no style. */
    fun css(): String = buildList {
        align?.let { add("text-align: ${it.css}") }
        fontSize?.let { add("font-size: $it") }
        if (bold) add("font-weight: bold")
        if (italic) add("font-style: italic")
        if (underline) add("text-decoration: underline")
        colour?.let { add("color: $it") }
        other.forEach { (property, value) -> add("$property: $value") }
    }.joinToString("; ")

    companion object {
        /** Reads an inline style; anything the designer doesn't edit is kept in [other]. */
        fun parse(css: String): BlockStyle = declarations(css).fold(BlockStyle()) { style, (property, value) ->
            val lower = value.lowercase()
            when {
                property == "text-align" && BlockAlign.of(lower) != null && style.align == null ->
                    style.copy(align = BlockAlign.of(lower))
                property == "font-size" && style.fontSize == null -> style.copy(fontSize = value)
                property == "font-weight" && lower in BoldWeights -> style.copy(bold = true)
                property == "font-style" && lower in ItalicStyles -> style.copy(italic = true)
                property in Decorations && lower == "underline" -> style.copy(underline = true)
                property == "color" && style.colour == null -> style.copy(colour = value)
                else -> style.copy(other = style.other + (property to value))
            }
        }

        private val BoldWeights = setOf("bold", "bolder", "600", "700", "800", "900")
        private val ItalicStyles = setOf("italic", "oblique")
        private val Decorations = setOf("text-decoration", "text-decoration-line")
    }
}

enum class BlockAlign(val css: String, val label: String) {
    Left("left", "Left"),
    Center("center", "Centre"),
    Right("right", "Right"),
    ;

    companion object {
        fun of(value: String): BlockAlign? = entries.firstOrNull { it.css == value }
    }
}

/** The designer's text sizes, relative to the card's own size so a note type's base size still counts. */
enum class BlockSize(val css: String?, val label: String) {
    Small("0.8em", "Small"),
    Normal(null, "Normal"),
    Large("1.4em", "Large"),
    Huge("2em", "Huge"),
    ;

    companion object {
        /** The preset a CSS size matches, or null for a size set some other way (kept as it is). */
        fun of(css: String?): BlockSize? = entries.firstOrNull { it.css == css?.trim() }
    }
}

/**
 * `property: value` pairs of an inline style, in order. Semicolons inside quotes or brackets (a font name, a
 * `url(…)`) don't split.
 */
internal fun declarations(css: String): List<Pair<String, String>> {
    val parts = mutableListOf<String>()
    val current = StringBuilder()
    var quote: Char? = null
    var depth = 0
    css.forEach { char ->
        when {
            quote != null -> if (char == quote) quote = null
            char == '"' || char == '\'' -> quote = char
            char == '(' -> depth++
            char == ')' -> depth = (depth - 1).coerceAtLeast(0)
        }
        if (char == ';' && quote == null && depth == 0) {
            parts += current.toString()
            current.clear()
        } else {
            current.append(char)
        }
    }
    parts += current.toString()
    return parts.mapNotNull { part ->
        val colon = part.indexOf(':')
        if (colon <= 0) return@mapNotNull null
        val property = part.substring(0, colon).trim().lowercase()
        val value = part.substring(colon + 1).trim()
        (property to value).takeIf { property.isNotEmpty() && value.isNotEmpty() }
    }
}
