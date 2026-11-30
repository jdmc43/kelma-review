package tech.kelma.app

import kotlin.io.encoding.Base64

/**
 * Text-to-speech on cards: `{{tts en_US:Field}}` (options such as `speed=1.2`, filters `cloze`, `cloze-only`,
 * `text`) and inline `[anki:tts lang=en_US]text[/anki:tts]`. Each becomes a sound entry named
 * `kelma-tts:LANG:SPEED:TEXT` (text in URL-safe base64), so it gets the same play button, autoplay and
 * replay as card audio; the platform audio player speaks it instead of playing a file.
 */
internal data class SpeechRequest(val language: String, val text: String, val speed: Double = 1.0) {
    /** BCP-47 form of the language (en_US → en-US) for the platform voices. */
    val languageTag: String get() = language.replace('_', '-')
}

internal object CardSpeech {
    private const val Prefix = "kelma-tts:"
    private val InlineTag = Regex(
        """\[anki:tts(?:\s+([^\]]*))?\]([\s\S]*?)\[/anki:tts\]""",
        RegexOption.IGNORE_CASE,
    )
    private val Option = Regex("""(\w+)=(\S+)""")
    private val ClozeAnswer = Regex("""\{\{c(\d+)::(.*?)(?:::(.*?))?\}\}""", RegexOption.DOT_MATCHES_ALL)

    fun isSpeech(filename: String): Boolean = filename.startsWith(Prefix)

    fun soundToken(request: SpeechRequest): String {
        if (request.text.isBlank()) return ""
        val text = Base64.UrlSafe.encode(request.text.encodeToByteArray()).trimEnd('=')
        return "[sound:$Prefix${request.language}:${request.speed}:$text]"
    }

    fun decode(filename: String): SpeechRequest? {
        if (!isSpeech(filename)) return null
        val parts = filename.removePrefix(Prefix).split(':', limit = 3)
        if (parts.size != 3) return null
        val text = runCatching {
            Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(parts[2]).decodeToString()
        }.getOrNull() ?: return null
        return SpeechRequest(parts[0], text, parts[1].toDoubleOrNull()?.coerceIn(0.25, 4.0) ?: 1.0)
    }

    /**
     * A `tts …` template expression (without the braces) for this card side, or null when it is not one.
     * The field is spoken, not shown, as in desktop decks that use it.
     */
    fun renderExpression(expression: String, fields: Map<String, String>, cardOrdinal: Int, answerSide: Boolean): String? {
        if (!expression.startsWith("tts ", ignoreCase = true)) return null
        val parts = expression.split(':')
        val head = parts.first().substring(4).trim().split(Regex("""\s+"""))
        val language = head.firstOrNull { '=' !in it }?.takeIf { it.isNotBlank() } ?: return ""
        val speed = head.mapNotNull { Option.matchEntire(it) }
            .firstOrNull { it.groupValues[1].equals("speed", ignoreCase = true) }
            ?.groupValues?.get(2)?.toDoubleOrNull() ?: 1.0
        val filters = parts.drop(1).dropLast(1).map { it.trim().lowercase() }
        val raw = fields[parts.last().trim()].orEmpty()
        val text = when {
            "cloze-only" in filters -> clozeOnly(raw, cardOrdinal + 1, answerSide)
            "cloze" in filters -> clozeText(raw, cardOrdinal + 1, answerSide)
            else -> raw
        }
        return soundToken(SpeechRequest(language, text.asPlainCardText(), speed))
    }

    /** Replaces inline `[anki:tts …]text[/anki:tts]` with a speech sound entry. */
    fun replaceInlineTags(html: String): String = InlineTag.replace(html) { match ->
        val options = Option.findAll(match.groupValues[1]).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
        val language = options["lang"] ?: return@replace ""
        soundToken(SpeechRequest(language, match.groupValues[2].asPlainCardText(), options["speed"]?.toDoubleOrNull() ?: 1.0))
    }

    private fun clozeText(value: String, target: Int, answerSide: Boolean): String = ClozeAnswer.replace(value) { match ->
        when {
            match.groupValues[1].toIntOrNull() != target -> match.groupValues[2]
            answerSide -> match.groupValues[2]
            else -> "blank"
        }
    }

    private fun clozeOnly(value: String, target: Int, answerSide: Boolean): String {
        if (!answerSide) return ""
        return ClozeAnswer.findAll(value).filter { it.groupValues[1].toIntOrNull() == target }
            .joinToString(", ") { it.groupValues[2] }
    }
}
