package tech.kelma.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/** Days between reviews from which a card is stable (Anki's mature). */
internal const val StableIntervalDays = 21

/**
 * A card's stage in the words Kelma uses, and in kelma.tech's subtitle colours (the marks under words in the
 * subtitles), so a word and its card look the same in every Kelma app: blue for a card not reviewed yet, orange
 * while it is in its review steps, violet while it is being memorized (interval under 21 days), green once stable.
 */
internal enum class CardStage(val label: String, private val onDark: Color, private val onLight: Color) {
    Unreviewed("Unreviewed", Color(0xFF60A5FA), Color(0xFF2563EB)),
    InReview("In Review", Color(0xFFFB923C), Color(0xFFEA580C)),
    Memorizing("Memorizing", Color(0xFFA78BFA), Color(0xFF7C3AED)),
    Stable("Stable", Color(0xFF34D399), Color(0xFF15803D)),
    ;

    /** The stage's colour on the scheme in use: the same hues, deeper on the Kelma scheme's light paper. */
    val color: Color get() = if (KelmaColorSchemeState.light) onLight else onDark
}

/** The stage of a card with this schedule (none: never reviewed). */
internal fun cardStageOf(schedule: LocalCardSchedule?): CardStage = when {
    schedule == null -> CardStage.Unreviewed
    schedule.phase != ReviewPhase.Review -> CardStage.InReview
    schedule.scheduledDays >= StableIntervalDays -> CardStage.Stable
    else -> CardStage.Memorizing
}

/** How many cards are at each stage, and how many are suspended (set aside, so at none). */
data class CardStageCounts(
    val unreviewed: Int = 0,
    val inReview: Int = 0,
    val memorizing: Int = 0,
    val stable: Int = 0,
    val suspended: Int = 0,
) {
    val total: Int get() = unreviewed + inReview + memorizing + stable + suspended

    internal operator fun get(stage: CardStage): Int = when (stage) {
        CardStage.Unreviewed -> unreviewed
        CardStage.InReview -> inReview
        CardStage.Memorizing -> memorizing
        CardStage.Stable -> stable
    }

    /** For screen readers: "51 unreviewed, 3 in review, 39 memorizing, 3 stable". */
    internal fun spoken(): String {
        val named = CardStage.entries.map { this[it] to it.label.lowercase() } + listOf(suspended to "suspended")
        val parts = named.filter { (count, _) -> count > 0 }.map { (count, name) -> "$count $name" }
        return parts.joinToString(", ").ifEmpty { "No cards" }
    }
}

internal fun cardStageCounts(cards: List<SyncCard>, schedules: Map<Long, LocalCardSchedule>): CardStageCounts {
    val active = cards.filter { it.studyState == CardStudyState.Active }
    val stages = active.groupingBy { cardStageOf(schedules[it.cardId]) }.eachCount()
    return CardStageCounts(
        unreviewed = stages[CardStage.Unreviewed] ?: 0,
        inReview = stages[CardStage.InReview] ?: 0,
        memorizing = stages[CardStage.Memorizing] ?: 0,
        stable = stages[CardStage.Stable] ?: 0,
        suspended = cards.size - active.size,
    )
}

/** Cards by stage as one bar in the stage colours; suspended cards leave the track showing. */
@Composable
internal fun CardStageBar(counts: CardStageCounts, track: Color, height: Dp, modifier: Modifier = Modifier) {
    Row(modifier.height(height).clip(RoundedCornerShape(height / 2)).background(track)) {
        CardStage.entries.forEach { stage ->
            val count = counts[stage]
            if (count > 0) Box(Modifier.weight(count.toFloat()).fillMaxHeight().background(stage.color))
        }
        if (counts.suspended > 0) Spacer(Modifier.weight(counts.suspended.toFloat()))
    }
}

/** The stage a stats row (the web review's shared keys: Learning, Young, Mature) is shown as. */
internal fun cardStageLabel(key: String): String = when (key) {
    "Learning" -> CardStage.InReview.label
    "Young" -> CardStage.Memorizing.label
    "Mature" -> CardStage.Stable.label
    else -> key
}
