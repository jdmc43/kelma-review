package tech.kelma.app

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import kotlinx.coroutines.delay

/**
 * The current card's answer time: it runs from when the card appeared, minus the time the learner spent
 * with the assistant (paused at [pausedAtMillis]), so asking about a card never counts as answering it.
 */
internal data class ReviewAnswerClock(val startedAtMillis: Long, val pausedAtMillis: Long? = null) {
    fun paused(nowMillis: Long): ReviewAnswerClock = if (pausedAtMillis != null) this else copy(pausedAtMillis = nowMillis)

    fun resumed(nowMillis: Long): ReviewAnswerClock {
        val pausedAt = pausedAtMillis ?: return this
        return ReviewAnswerClock(startedAtMillis + (nowMillis - pausedAt).coerceAtLeast(0L))
    }

    /** A new card starts at zero, still paused if the assistant has the learner's attention. */
    fun restarted(nowMillis: Long): ReviewAnswerClock = ReviewAnswerClock(nowMillis, pausedAtMillis?.let { nowMillis })

    fun elapsed(nowMillis: Long): Long = ((pausedAtMillis ?: nowMillis) - startedAtMillis).coerceAtLeast(0L)
}

/**
 * When the current card appeared (and when its timer was paused for the assistant), the most a review
 * records (the deck's maximum answer time), when this review round began (the reviewer was opened; null
 * hides the round timer), how many cards this round finished for today (null hides that count), and how
 * much of the deck's day is done (the deck list's Done column; null when the day holds nothing).
 */
internal data class AnswerTimerSpec(
    val startedAtMillis: Long,
    val maximumMillis: Long,
    val roundStartedAtMillis: Long? = null,
    val finishedCards: Int? = null,
    val pausedAtMillis: Long? = null,
    val dayShare: Float? = null,
)

/**
 * Time spent on the current card (m:ss), counting from when it appeared and standing still while paused
 * for the assistant. It stops at the deck's maximum answer time and turns red there, as that is the most a
 * review records.
 */
@Composable
internal fun ReviewAnswerTimer(
    startedAtMillis: Long,
    maximumMillis: Long,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    pausedAtMillis: Long? = null,
) {
    var now by remember(startedAtMillis) { mutableLongStateOf(currentEpochMillis()) }
    LaunchedEffect(startedAtMillis, pausedAtMillis) {
        while (pausedAtMillis == null) {
            now = currentEpochMillis()
            delay(250)
        }
    }
    val elapsed = ((pausedAtMillis ?: now) - startedAtMillis).coerceIn(0L, maximumMillis.coerceAtLeast(1_000L))
    val atLimit = elapsed >= maximumMillis
    val label = formatAnswerTimer(elapsed)
    Text(
        label,
        modifier = modifier.testTag("review-answer-timer").semantics {
            contentDescription = if (atLimit) "Time on this card: $label, the most a review records" else "Time on this card: $label"
        },
        color = if (atLimit) KelmaColors.Bad else color,
        fontSize = fontSize,
        fontWeight = FontWeight.Bold,
    )
}

/**
 * Time since this review round began (m:ss, or h:mm:ss after an hour): the reviewer was opened, not the
 * whole day. It sits opposite the card timer.
 */
@Composable
internal fun ReviewRoundTimer(
    startedAtMillis: Long,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
) {
    var now by remember(startedAtMillis) { mutableLongStateOf(currentEpochMillis()) }
    LaunchedEffect(startedAtMillis) {
        while (true) {
            now = currentEpochMillis()
            delay(250)
        }
    }
    val label = formatRoundTimer(now - startedAtMillis)
    Text(
        label,
        modifier = modifier.testTag("review-round-timer").semantics {
            contentDescription = "Time in this review: $label"
        },
        color = color,
        fontSize = fontSize,
        fontWeight = FontWeight.Bold,
    )
}

internal fun formatRoundTimer(millis: Long): String {
    val seconds = millis.coerceAtLeast(0L) / 1_000L
    val hours = seconds / 3_600
    val minutes = (seconds % 3_600) / 60
    val secs = (seconds % 60).toString().padStart(2, '0')
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$secs" else "$minutes:$secs"
}

internal fun formatAnswerTimer(millis: Long): String {
    val seconds = millis.coerceAtLeast(0L) / 1_000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/** "Studied 77 cards in 6 minutes today (4.7s/card)", like the desktop deck screen; null before studying. */
internal fun studiedTodaySummary(cards: Int, millis: Long): String? {
    if (cards <= 0) return null
    val minutes = millis / 60_000.0
    val minutesText = when {
        millis <= 0L -> null
        minutes < 1.0 -> "less than a minute"
        minutes < 10.0 -> "${(minutes * 10).toLong() / 10.0} minutes".replace(".0 minutes", " minutes")
        else -> "${minutes.toLong()} minutes"
    }
    val perCard = if (millis > 0L) " (${(millis / cards / 100) / 10.0}s/card)" else ""
    val cardWord = if (cards == 1) "card" else "cards"
    return if (minutesText == null) "Studied $cards $cardWord today" else "Studied $cards $cardWord in $minutesText today$perCard"
}
