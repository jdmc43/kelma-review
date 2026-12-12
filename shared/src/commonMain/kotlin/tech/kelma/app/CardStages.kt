package tech.kelma.app

import androidx.compose.ui.graphics.Color

/**
 * A card's stage in the words Kelma uses, and in kelma.tech's subtitle colours (the marks under words in the
 * subtitles), so a word and its card look the same in every Kelma app: blue for a card not reviewed yet, orange
 * while it is in its review steps, violet while it is being memorized (interval under 21 days), green once stable.
 */
internal enum class CardStage(val label: String, val color: Color) {
    Unreviewed("Unreviewed", Color(0xFF60A5FA)),
    InReview("In Review", Color(0xFFFB923C)),
    Memorizing("Memorizing", Color(0xFFA78BFA)),
    Stable("Stable", Color(0xFF34D399)),
}

/** The stage a stats row (the web review's shared keys: Learning, Young, Mature) is shown as. */
internal fun cardStageLabel(key: String): String = when (key) {
    "Learning" -> CardStage.InReview.label
    "Young" -> CardStage.Memorizing.label
    "Mature" -> CardStage.Stable.label
    else -> key
}
