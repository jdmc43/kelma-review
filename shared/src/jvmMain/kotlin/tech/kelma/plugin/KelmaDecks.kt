package tech.kelma.plugin

/** A deck's counts for today, as the deck list shows them. */
data class KelmaDeckCounts(
    val deck: String,
    /** Cards to study today, after the daily limits, with those of its subdecks. */
    val newCount: Int,
    val learningCount: Int,
    val reviewCount: Int,
    /** The cards in the deck itself, not its subdecks. */
    val cardCount: Int,
)

/** A deck options preset: the decks that use it share its options. */
data class KelmaPreset(val id: String, val name: String, val options: KelmaDeckOptions, val decks: List<String>)

/**
 * The deck options a plugin reads and changes, in the Options screen's terms. Saving them keeps the others (FSRS
 * parameters, the order cards come in) as they are.
 */
data class KelmaDeckOptions(
    val newCardsPerDay: Int,
    val maximumReviewsPerDay: Int,
    val learningStepsMinutes: List<Int>,
    val relearningStepsMinutes: List<Int>,
    /** The chance of remembering a card when it comes due, from 0.7 to 0.99. */
    val desiredRetention: Double,
    val maximumIntervalDays: Int,
    /** Answers longer than this count as this long. */
    val maximumAnswerSeconds: Int,
    val autoplayAudio: Boolean,
    val buryNewSiblings: Boolean,
    val buryReviewSiblings: Boolean,
    val buryInterdayLearningSiblings: Boolean,
    /** Hold back cards until the cards they build on are answered correctly. */
    val usePrerequisites: Boolean,
)
