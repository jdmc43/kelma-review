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

/** When the current card appeared, and the most a review records (the deck's maximum answer time). */
internal data class AnswerTimerSpec(val startedAtMillis: Long, val maximumMillis: Long)

/**
 * Time spent on the current card (m:ss), counting from when it appeared. It stops at the deck's maximum
 * answer time and turns red there, as that is the most a review records.
 */
@Composable
internal fun ReviewAnswerTimer(
    startedAtMillis: Long,
    maximumMillis: Long,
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
    val elapsed = (now - startedAtMillis).coerceIn(0L, maximumMillis.coerceAtLeast(1_000L))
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

internal fun formatAnswerTimer(millis: Long): String {
    val seconds = millis.coerceAtLeast(0L) / 1_000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/** "Studied 77 cards in 6 minutes today (4.7s/card)", like the desktop deck screen. */
internal fun studiedTodaySummary(cards: Int, millis: Long): String {
    if (cards <= 0) return "Ready to study"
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
