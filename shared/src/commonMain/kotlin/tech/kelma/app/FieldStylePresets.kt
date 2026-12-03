package tech.kelma.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * A named colour for formatting rules: a text colour for light cards, a lighter one for dark (night-mode)
 * cards, both readable (WCAG AA, 4.5:1) on their background, and a highlight base drawn translucent.
 */
data class FieldColorPreset(val id: String, val label: String, val light: String, val dark: String, val highlight: String)

/** The CSS a colour becomes on light and on dark cards. */
internal data class ThemedCss(val light: String, val dark: String)

object FieldStylePresets {
    // The same names and light/dark values as the card designer's palette, so rules and designed cards match.
    val colors: List<FieldColorPreset> = listOf(
        FieldColorPreset("blue", "Blue", "#2563eb", "#93c5fd", "#60a5fa"),
        FieldColorPreset("red", "Red", "#dc2626", "#fca5a5", "#f87171"),
        FieldColorPreset("green", "Green", "#15803d", "#86efac", "#4ade80"),
        FieldColorPreset("orange", "Orange", "#c2410c", "#fdba74", "#fb923c"),
        FieldColorPreset("purple", "Purple", "#7e22ce", "#d8b4fe", "#c084fc"),
        FieldColorPreset("teal", "Teal", "#0f766e", "#5eead4", "#2dd4bf"),
        FieldColorPreset("pink", "Pink", "#be185d", "#f9a8d4", "#f472b6"),
        FieldColorPreset("amber", "Amber", "#a16207", "#fde047", "#facc15"),
        FieldColorPreset("grey", "Grey", "#4b5563", "#d1d5db", "#9ca3af"),
    )

    /** Colours offered first for a new value row, in order: the classic der/die/das blue, red, green. */
    val sequence: List<String> = listOf("blue", "red", "green", "orange", "purple", "teal", "pink", "amber")

    private val aliases = mapOf("gray" to "grey", "yellow" to "amber")

    fun preset(id: String?): FieldColorPreset? {
        val name = id?.trim()?.lowercase() ?: return null
        val canonical = aliases[name] ?: name
        return colors.firstOrNull { it.id == canonical }
    }

    /** A preset id or `#rgb`/`#rrggbb`; anything else is not a colour. */
    fun isColor(value: String?): Boolean = preset(value) != null || hexRgb(value) != null

    /** Text colour on light and dark cards; a custom colour is lightened for dark cards. */
    internal fun textCss(value: String?): ThemedCss? {
        preset(value)?.let { return ThemedCss(it.light, it.dark) }
        val rgb = hexRgb(value) ?: return null
        return ThemedCss(rgb.hex(), rgb.lightenedForDark().hex())
    }

    /** Highlight (background) on light and dark cards: the colour drawn translucent, so text stays readable. */
    internal fun highlightCss(value: String?): ThemedCss? {
        val rgb = preset(value)?.let { hexRgb(it.highlight) } ?: hexRgb(value) ?: return null
        return ThemedCss(rgb.rgba(LightHighlightAlpha), rgb.rgba(DarkHighlightAlpha))
    }

    /** The colour a swatch shows for [value] (its dark-card text colour, as Kelma Review's cards are dark). */
    fun swatch(value: String?, dark: Boolean): String? = textCss(value)?.let { if (dark) it.dark else it.light }

    /** WCAG contrast ratio between two `#rrggbb` colours. */
    fun contrast(first: String, second: String): Double {
        val other = hexRgb(second) ?: return 1.0
        return hexRgb(first)?.contrastWith(other) ?: 1.0
    }

    private const val LightHighlightAlpha = 0.35
    private const val DarkHighlightAlpha = 0.32
}

internal data class Rgb(val red: Int, val green: Int, val blue: Int) {
    fun hex(): String = "#" + listOf(red, green, blue).joinToString("") { it.toString(16).padStart(2, '0') }

    fun rgba(alpha: Double): String = "rgba($red,$green,$blue,$alpha)"

    fun luminance(): Double {
        fun channel(value: Int): Double {
            val c = value / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(red) + 0.7152 * channel(green) + 0.0722 * channel(blue)
    }

    /** The same hue, lighter until it reads on the lightest dark card Kelma or Anki draws (4.5:1). */
    fun lightenedForDark(): Rgb {
        val r = red / 255.0
        val g = green / 255.0
        val b = blue / 255.0
        val high = max(r, max(g, b))
        val low = min(r, min(g, b))
        val delta = high - low
        var lightness = (high + low) / 2
        val saturation = if (delta == 0.0) 0.0 else delta / (1 - abs(2 * lightness - 1))
        val hue = when {
            delta == 0.0 -> 0.0
            high == r -> 60 * (((g - b) / delta).mod(6.0))
            high == g -> 60 * ((b - r) / delta + 2)
            else -> 60 * ((r - g) / delta + 4)
        }
        var color = this
        while (color.contrastWith(DarkCard) < MinContrast && lightness < 1.0) {
            lightness = (lightness + 0.02).coerceAtMost(1.0)
            color = hsl(hue, saturation, lightness)
        }
        return color
    }

    fun contrastWith(other: Rgb): Double {
        val a = luminance()
        val b = other.luminance()
        return (max(a, b) + 0.05) / (min(a, b) + 0.05)
    }

    private companion object {
        const val MinContrast = 4.5
        val DarkCard = Rgb(0x3a, 0x3a, 0x3a)

        fun hsl(hue: Double, saturation: Double, lightness: Double): Rgb {
            val chroma = (1 - abs(2 * lightness - 1)) * saturation
            val x = chroma * (1 - abs((hue / 60).mod(2.0) - 1))
            val m = lightness - chroma / 2
            val (r, g, b) = when ((hue / 60).toInt()) {
                0 -> Triple(chroma, x, 0.0)
                1 -> Triple(x, chroma, 0.0)
                2 -> Triple(0.0, chroma, x)
                3 -> Triple(0.0, x, chroma)
                4 -> Triple(x, 0.0, chroma)
                else -> Triple(chroma, 0.0, x)
            }
            fun channel(value: Double) = ((value + m) * 255).roundToInt().coerceIn(0, 255)
            return Rgb(channel(r), channel(g), channel(b))
        }
    }
}

private val HexColor = Regex("^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$")

internal fun hexRgb(value: String?): Rgb? {
    val digits = value?.trim()?.takeIf(HexColor::matches)?.drop(1) ?: return null
    val full = if (digits.length == 3) digits.map { "$it$it" }.joinToString("") else digits
    return Rgb(full.substring(0, 2).toInt(16), full.substring(2, 4).toInt(16), full.substring(4, 6).toInt(16))
}
