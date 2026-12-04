package tech.kelma.app

/**
 * Named card colours that stay readable on light and dark cards. A template uses one as
 * `var(--kelma-blue,#2563EB)`: the light value is the fallback, so the colour works even without Kelma's CSS,
 * and one line of note type CSS ([nightCss]) swaps in the lighter value on dark cards (Anki's night mode,
 * Kelma Review, the web review in dark mode). Plain CSS, so cards look the same in Anki after export.
 */
data class CardColour(val name: String, val label: String, val light: String, val dark: String) {
    /** The CSS value a template uses for this colour. */
    val css: String get() = "var(--kelma-$name,$light)"
}

object CardPalette {
    val colours: List<CardColour> = listOf(
        CardColour("red", "Red", "#DC2626", "#FCA5A5"),
        CardColour("orange", "Orange", "#C2410C", "#FDBA74"),
        CardColour("amber", "Amber", "#A16207", "#FDE047"),
        CardColour("green", "Green", "#15803D", "#86EFAC"),
        CardColour("teal", "Teal", "#0F766E", "#5EEAD4"),
        CardColour("blue", "Blue", "#2563EB", "#93C5FD"),
        CardColour("purple", "Purple", "#7E22CE", "#D8B4FE"),
        CardColour("pink", "Pink", "#BE185D", "#F9A8D4"),
        CardColour("grey", "Grey", "#4B5563", "#D1D5DB"),
    )

    private const val Marker = "/* Kelma colours on dark cards */"
    private val Reference = Regex("""var\(\s*--kelma-([a-z]+)\s*,\s*(#[0-9A-Fa-f]{3,8})\s*\)""")

    /** The palette colour a CSS colour value names, if it is one of ours. */
    fun colourOf(value: String?): CardColour? {
        val match = value?.trim()?.let(Reference::matchEntire) ?: return null
        return colours.firstOrNull { it.name == match.groupValues[1] }
    }

    /** One CSS line giving every palette colour its dark-card value. */
    val nightCss: String = colours.joinToString(
        separator = " ",
        prefix = "$Marker .nightMode, .night_mode { ",
        postfix = " }",
    ) { "--kelma-${it.name}: ${it.dark};" }

    /**
     * [css] with the current palette line when a template uses a palette colour: an older line is replaced,
     * and nothing changes when no template does (or the line is already current).
     */
    fun ensureNightCss(css: String, templates: List<String>): String {
        val existing = css.lines().indexOfFirst { it.trimStart().startsWith(Marker) }
        if (existing >= 0) {
            val lines = css.lines().toMutableList()
            if (lines[existing].trim() == nightCss) return css
            lines[existing] = nightCss
            return lines.joinToString("\n")
        }
        if (templates.none { Reference.containsMatchIn(it) }) return css
        val separator = if (css.isEmpty() || css.endsWith("\n")) "" else "\n"
        return "$css$separator$nightCss\n"
    }
}
