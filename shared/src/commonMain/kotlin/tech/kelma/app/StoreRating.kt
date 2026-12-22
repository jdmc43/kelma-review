package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

/**
 * Asking for a store rating, on iPhone and iPad (Apple's own sheet, which Apple shows at most three times a year;
 * Google's is a closed library this open-source app doesn't take in). Asked once a deck is complete, on the fifth day
 * someone completes one, and then at most every four months.
 */
@Serializable
internal data class StoreRatingState(
    /** The days (since 1970) a deck was completed, since the last time it asked. */
    val days: List<Long> = emptyList(),
    val askedOn: Long? = null,
)

internal const val StoreRatingDays = 5
internal const val StoreRatingPauseDays = 120L
internal const val StoreRatingMinimumCards = 10

/** The state after completing a deck on this day, and whether to ask now. */
internal fun StoreRatingState.completedOn(day: Long): Pair<StoreRatingState, Boolean> {
    val counted = (days + day).distinct().takeLast(StoreRatingDays)
    val waited = askedOn == null || day - askedOn >= StoreRatingPauseDays
    return if (counted.size >= StoreRatingDays && waited) StoreRatingState(askedOn = day) to true
    else copy(days = counted) to false
}

internal object StoreRatingPrompt {
    // Counts a completed deck in this device's registry and says whether to ask (set by the app).
    internal var completed: ((Long) -> Boolean)? = null
}

/** On the page a finished deck ends on: counts it, and asks when it is time. */
@Composable
internal fun AskForRatingOnCompletion(cardCount: Int, finished: Boolean) {
    if (!asksForStoreRating || !finished || cardCount < StoreRatingMinimumCards || LocalGuidedReview.current != null) return
    LaunchedEffect(Unit) {
        val ask = StoreRatingPrompt.completed?.invoke(currentEpochMillis() / MillisPerDay) == true
        if (!ask) return@LaunchedEffect
        delay(1_200) // the page is read first
        requestStoreRating()
    }
}

/** Whether this device's store has a rating sheet the app can ask for. */
internal expect val asksForStoreRating: Boolean

internal expect fun requestStoreRating()
