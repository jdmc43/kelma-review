package tech.kelma.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/** Semantic colours for the assistant, taken from the desktop or mobile theme family. */
internal data class AssistantPalette(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val border: Color,
    val text: Color,
    val secondary: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val good: Color,
    val bad: Color,
)

internal fun assistantPalette(desktop: Boolean): AssistantPalette = if (desktop) {
    AssistantPalette(
        background = KelmaDesktopColors.Background,
        surface = KelmaDesktopColors.Surface,
        surfaceHigh = KelmaDesktopColors.SurfaceHigh,
        border = KelmaDesktopColors.Border,
        text = KelmaDesktopColors.TextPrimary,
        secondary = KelmaDesktopColors.TextSecondary,
        muted = KelmaDesktopColors.TextMuted,
        accent = KelmaDesktopColors.Accent,
        onAccent = KelmaDesktopColors.Background,
        good = KelmaColors.Good,
        bad = KelmaColors.Bad,
    )
} else {
    AssistantPalette(
        background = KelmaColors.Background,
        surface = KelmaColors.Surface,
        surfaceHigh = KelmaColors.SurfaceHigh,
        border = KelmaColors.Hairline,
        text = KelmaColors.TextPrimary,
        secondary = KelmaColors.TextSecondary,
        muted = KelmaColors.TextMuted,
        accent = KelmaColors.Gold,
        onAccent = KelmaColors.Background,
        good = KelmaColors.Good,
        bad = KelmaColors.Bad,
    )
}

private val BoldSpan = Regex("""\*\*(.+?)\*\*""")
private val CodeSpan = Regex("""`([^`]+)`""")
private val ItalicSpan = Regex("""\*([^*\s][^*\n]*?)\*""")
private val Heading = Regex("""^#{1,6}\s+""")

/**
 * The small Markdown subset the assistant writes: headings, bullet and numbered lines, **bold** and
 * `code`. Anything else stays literal, so model output can never inject markup.
 */
internal fun assistantMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    text.lines().forEachIndexed { index, rawLine ->
        if (index > 0) append('\n')
        var line = rawLine
        val heading = Heading.find(line) != null
        if (heading) line = line.replace(Heading, "")
        val trimmed = line.trimStart()
        if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
            append("  • ")
            line = trimmed.drop(2)
        }
        if (heading) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(line) } else appendInline(line)
    }
}

private fun AnnotatedString.Builder.appendInline(line: String) {
    var cursor = 0
    val spans = (
        BoldSpan.findAll(line).map { it to SpanStyle(fontWeight = FontWeight.Bold) } +
            CodeSpan.findAll(line).map { it to SpanStyle(fontFamily = FontFamily.Monospace) } +
            ItalicSpan.findAll(line).map { it to SpanStyle(fontStyle = FontStyle.Italic) }
        ).sortedWith(compareBy({ it.first.range.first }, { -it.first.value.length }))
    spans.forEach { (match, style) ->
        if (match.range.first < cursor) return@forEach
        append(line.substring(cursor, match.range.first))
        withStyle(style) { append(match.groupValues[1]) }
        cursor = match.range.last + 1
    }
    append(line.substring(cursor))
}
