package tech.kelma.app

/**
 * This text with its maths (`\(…\)`, `\[…\]`) written out in Unicode, for one-line previews such as the card
 * browser's rows: `\(\sqrt{144}\)` reads √144, `\(x^2 + 1\)` reads x² + 1 and `\(\tfrac{1}{3}\)` reads ⅓. The card
 * itself is still typeset; this is a readable approximation of the TeX, not a renderer.
 */
internal fun String.withReadableMath(): String {
    val regions = CardMath.regions(this)
    if (regions.isEmpty()) return this
    val readable = StringBuilder(length)
    var cursor = 0
    for (region in regions) {
        readable.append(this, cursor, region.first)
        readable.append(readableTex(substring(region.first + 2, region.last - 1)))
        cursor = region.last + 1
    }
    return readable.append(this, cursor, length).toString()
}

/** One TeX formula (without its delimiters) in Unicode: `\frac{d}{dx}x^2` reads d/dx x². */
internal fun readableTex(tex: String): String =
    TexReader(tex).readAll().replace(RepeatedSpaces, " ").replace(SpaceBeforePunctuation, "$1").trim()

private class TexReader(private val tex: String) {
    private var index = 0

    fun readAll(): String = buildString { while (index < tex.length) append(readAtom()) }

    /** One unit: a group's content, a command with its arguments, a script, or one character. */
    private fun readAtom(): String {
        val char = tex[index++]
        return when (char) {
            '{' -> readGroupContent()
            '}' -> ""
            '\\' -> readCommand()
            '^' -> script(readArgument(), Superscripts, '^')
            '_' -> script(readArgument(), Subscripts, '_')
            '~', '&' -> " "
            '-' -> "−"
            '\'' -> "′"
            else -> char.toString()
        }
    }

    /** The rest of a group whose `{` was just read, up to its `}`. */
    private fun readGroupContent(): String = buildString {
        while (index < tex.length && tex[index] != '}') append(readAtom())
        if (index < tex.length) index++
    }

    /** A command's argument: a group, a command or one character. */
    private fun readArgument(): String {
        skipSpaces()
        if (index >= tex.length) return ""
        return when (tex[index]) {
            '{' -> { index++; readGroupContent() }
            '\\' -> { index++; readCommand() }
            else -> readAtom()
        }
    }

    private fun readCommand(): String {
        if (index >= tex.length) return ""
        val start = index
        if (tex[index].isLetter()) {
            while (index < tex.length && tex[index].isLetter()) index++
        } else {
            index++
        }
        val name = tex.substring(start, index)
        // TeX ignores the spaces after a control word: \pi r reads πr. Before an operator they read as written.
        if (name.first().isLetter()) {
            var next = index
            while (next < tex.length && tex[next].isWhitespace()) next++
            if (next < tex.length && tex[next].isLetterOrDigit()) index = next
        }
        return command(name)
    }

    private fun command(name: String): String = when (name) {
        "frac", "dfrac", "tfrac", "cfrac" -> fraction(readArgument(), readArgument())
        "sqrt" -> root(readOptional(), readArgument())
        "mathbb" -> readArgument().map { DoubleStruck[it] ?: it }.joinToString("")
        "begin", "end" -> { readArgument(); " " }
        "left", "right", "bigl", "bigr", "Bigl", "Bigr", "big", "Big", "bigg", "Bigg" -> delimiter()
        in Ignored -> ""
        in Wrappers -> readArgument()
        in Accents -> readArgument().let { if (it.length == 1) it + Accents.getValue(name) else it }
        in Operators -> name + if (nextIsWordStart()) " " else ""
        in Relations -> " ${Symbols.getValue(name)} "
        else -> Symbols[name] ?: name
    }

    /** What follows `\left` or `\right`: its delimiter, nothing for the invisible `.`. */
    private fun delimiter(): String {
        skipSpaces()
        return when {
            index >= tex.length -> ""
            tex[index] == '.' -> { index++; "" }
            else -> readAtom()
        }
    }

    private fun readOptional(): String? {
        skipSpaces()
        if (index >= tex.length || tex[index] != '[') return null
        val end = tex.indexOf(']', index)
        if (end < 0) return null
        return TexReader(tex.substring(index + 1, end)).readAll().also { index = end + 1 }
    }

    private fun nextIsWordStart(): Boolean = index < tex.length && (tex[index].isLetterOrDigit() || tex[index] == '\\')

    private fun skipSpaces() {
        while (index < tex.length && tex[index].isWhitespace()) index++
    }
}

private fun fraction(numerator: String, denominator: String): String =
    VulgarFractions["$numerator/$denominator"] ?: "${grouped(numerator)}/${grouped(denominator)}"

private fun root(degree: String?, radicand: String): String {
    val sign = when (degree) {
        null, "", "2" -> "√"
        "3" -> "∛"
        "4" -> "∜"
        else -> script(degree, Superscripts, '^') + "√"
    }
    return sign + grouped(radicand)
}

/** [content] as a script when every character has a Unicode one, else written `^(…)` or `_(…)`. */
private fun script(content: String, scripts: Map<Char, Char>, marker: Char): String = when {
    content.isBlank() -> ""
    content.all { it in scripts } -> content.map(scripts::getValue).joinToString("")
    content.length == 1 -> "$marker$content"
    else -> "$marker(${content.trim()})"
}

/** [part] in brackets when it has more than one term, so `\frac{a+b}{2}` reads (a + b)/2. */
private fun grouped(part: String): String {
    val trimmed = part.trim()
    return if (trimmed.any { it.isWhitespace() || it in Operations }) "($trimmed)" else trimmed
}

private val RepeatedSpaces = Regex("\\s+")
private val SpaceBeforePunctuation = Regex(" ([;,])")
private const val Operations = "+−-=±×÷·,<>≤≥"

private val Superscripts: Map<Char, Char> =
    ("0123456789+−-=()nixyktT′" zip "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁻⁼⁽⁾ⁿⁱˣʸᵏᵗᵀ′").toMap()
private val Subscripts: Map<Char, Char> =
    ("0123456789+−-=()aeoxijknmtpsrhl" zip "₀₁₂₃₄₅₆₇₈₉₊₋₋₌₍₎ₐₑₒₓᵢⱼₖₙₘₜₚₛᵣₕₗ").toMap()
private val DoubleStruck: Map<Char, Char> = ("NZQRCP" zip "ℕℤℚℝℂℙ").toMap()

private val VulgarFractions = mapOf(
    "1/2" to "½", "1/3" to "⅓", "2/3" to "⅔", "1/4" to "¼", "3/4" to "¾", "1/5" to "⅕", "1/6" to "⅙",
    "1/8" to "⅛", "3/8" to "⅜", "5/8" to "⅝", "7/8" to "⅞",
)

private val Ignored = setOf(
    "displaystyle", "textstyle", "scriptstyle", "limits", "nolimits", "!", "middle",
)

private val Wrappers = setOf(
    "text", "textrm", "textbf", "textit", "textsf", "texttt", "mathrm", "mathbf", "mathit", "mathsf", "mathtt",
    "mathcal", "mathscr", "mathfrak", "operatorname", "boldsymbol", "bm", "mbox", "hbox", "underline", "overline",
)

private val Accents = mapOf(
    "vec" to "\u20D7", "bar" to "\u0304", "hat" to "\u0302", "widehat" to "\u0302", "tilde" to "\u0303",
    "widetilde" to "\u0303", "dot" to "\u0307", "ddot" to "\u0308",
)

private val Operators = setOf(
    "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "log", "ln",
    "lg", "exp", "lim", "max", "min", "sup", "inf", "det", "gcd", "deg", "arg", "dim", "ker", "Pr", "mod",
)

/** Binary operators and relations, written with a space on each side as TeX sets them. */
private val Relations = setOf(
    "times", "cdot", "div", "pm", "mp", "le", "leq", "ge", "geq", "neq", "ne", "approx", "equiv", "sim", "simeq",
    "cong", "propto", "ll", "gg", "to", "rightarrow", "leftarrow", "gets", "leftrightarrow", "Rightarrow",
    "Leftarrow", "Leftrightarrow", "implies", "iff", "mapsto", "in", "notin", "ni", "subset", "subseteq", "supset",
    "supseteq", "cup", "cap", "setminus", "land", "wedge", "lor", "vee", "oplus", "otimes", "mid", "parallel",
)

private val Symbols = mapOf(
    // Spacing and escapes
    "," to " ", ";" to " ", ":" to " ", " " to " ", "quad" to " ", "qquad" to " ", "\\" to "; ",
    "{" to "{", "}" to "}", "%" to "%", "$" to "$", "&" to "&", "#" to "#", "_" to "_", "|" to "‖",
    // Greek
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ε", "varepsilon" to "ε",
    "zeta" to "ζ", "eta" to "η", "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
    "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ", "pi" to "π", "varpi" to "ϖ", "rho" to "ρ",
    "sigma" to "σ", "tau" to "τ", "upsilon" to "υ", "phi" to "ϕ", "varphi" to "φ", "chi" to "χ", "psi" to "ψ",
    "omega" to "ω", "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ", "Pi" to "Π",
    "Sigma" to "Σ", "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
    // Operators and relations
    "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "mp" to "∓", "ast" to "∗", "star" to "⋆",
    "circ" to "∘", "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "neq" to "≠", "ne" to "≠",
    "approx" to "≈", "equiv" to "≡", "sim" to "∼", "simeq" to "≃", "cong" to "≅", "propto" to "∝",
    "ll" to "≪", "gg" to "≫", "lt" to "<", "gt" to ">", "mid" to "∣", "parallel" to "∥", "perp" to "⊥",
    // Big operators and calculus
    "sum" to "∑", "prod" to "∏", "coprod" to "∐", "int" to "∫", "iint" to "∬", "iiint" to "∭", "oint" to "∮",
    "partial" to "∂", "nabla" to "∇", "infty" to "∞",
    // Arrows
    "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "gets" to "←", "leftrightarrow" to "↔",
    "Rightarrow" to "⇒", "Leftarrow" to "⇐", "Leftrightarrow" to "⇔", "implies" to "⇒", "iff" to "⇔",
    "mapsto" to "↦", "uparrow" to "↑", "downarrow" to "↓",
    // Sets and logic
    "in" to "∈", "notin" to "∉", "ni" to "∋", "subset" to "⊂", "subseteq" to "⊆", "supset" to "⊃",
    "supseteq" to "⊇", "cup" to "∪", "cap" to "∩", "setminus" to "∖", "emptyset" to "∅", "varnothing" to "∅",
    "forall" to "∀", "exists" to "∃", "neg" to "¬", "lnot" to "¬", "land" to "∧", "wedge" to "∧", "lor" to "∨",
    "vee" to "∨", "oplus" to "⊕", "otimes" to "⊗",
    // Miscellaneous
    "ldots" to "…", "dots" to "…", "cdots" to "⋯", "vdots" to "⋮", "ddots" to "⋱", "prime" to "′",
    "degree" to "°", "angle" to "∠", "triangle" to "△", "hbar" to "ħ", "ell" to "ℓ", "Re" to "ℜ", "Im" to "ℑ",
    "aleph" to "ℵ", "langle" to "⟨", "rangle" to "⟩", "lfloor" to "⌊", "rfloor" to "⌋", "lceil" to "⌈",
    "rceil" to "⌉", "lvert" to "|", "rvert" to "|", "vert" to "|", "lVert" to "‖", "rVert" to "‖",
    "therefore" to "∴", "because" to "∵", "checkmark" to "✓",
)
