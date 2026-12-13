package tech.kelma.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/**
 * Whether the reviewer shows how many cards this review has finished for today, beside the round timer.
 * On by default; kept on this device like the round timer.
 */
object KelmaReviewFinishedCountState {
    var enabled: Boolean by mutableStateOf(true)

    // Where the choice is kept (this device's registry; set by the app).
    internal var save: ((Boolean) -> Unit)? = null

    fun choose(show: Boolean) {
        enabled = show
        save?.invoke(show)
    }
}

/** Options' Appearance switch for the finished-cards count. */
@Composable
internal fun ReviewFinishedCountOption(desktop: Boolean) {
    ReviewOptionSwitch(
        title = "Cards done this review",
        description = "How many cards you have finished for today since you started this review, " +
            "beside the round timer. Cards that come back later today are not counted.",
        checked = KelmaReviewFinishedCountState.enabled,
        onCheckedChange = KelmaReviewFinishedCountState::choose,
        testTag = "review-finished-count-option",
        desktop = desktop,
    )
}

/** "12 done": cards this review has taken out of review for today (ReviewSession.finishedCount). */
@Composable
internal fun ReviewFinishedCount(
    count: Int,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
) {
    Text(
        formatFinishedCount(count),
        modifier = modifier.testTag("review-finished-count").semantics {
            contentDescription = finishedCountDescription(count)
        },
        color = color,
        fontSize = fontSize,
        fontWeight = FontWeight.Bold,
    )
}

internal fun formatFinishedCount(count: Int): String = "${count.coerceAtLeast(0)} done"

internal fun finishedCountDescription(count: Int): String {
    val cards = if (count == 1) "card" else "cards"
    return "${count.coerceAtLeast(0)} $cards finished for today in this review"
}

/**
 * Beside "12 done" while reviewing: how much of the deck's day is done, as the deck list's Done column shows it (a
 * ring that fills, and the share), counting this review's finished cards as they go.
 */
@Composable
internal fun ReviewDayDone(share: Float, desktop: Boolean, fontSize: TextUnit, modifier: Modifier = Modifier) {
    val percent = "${(share.coerceIn(0f, 1f) * 100).toInt()}%"
    Row(
        modifier = modifier
            .testTag("review-day-done")
            .clearAndSetSemantics { contentDescription = "$percent of today done" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DayRing(
            share = share,
            size = if (desktop) 14.dp else 15.dp,
            track = if (desktop) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder,
        )
        Text(
            percent,
            modifier = Modifier.padding(start = 5.dp),
            color = if (desktop) KelmaDesktopColors.TextSecondary else KelmaColors.TextSecondary,
            fontSize = fontSize * 0.8f,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * How much of a deck's day is done now: the day as it stood when the review began ([atStart], the deck list's Done
 * column) with this review's [finished] cards added. Null when the day holds nothing to review.
 */
internal fun liveDayShare(atStart: ReviewStreak?, finished: Int): Float? {
    val day = atStart?.takeIf { it.todayCards > 0 } ?: return null
    return ((day.todayCardsDone + finished).toFloat() / day.todayCards).coerceIn(0f, 1f)
}
