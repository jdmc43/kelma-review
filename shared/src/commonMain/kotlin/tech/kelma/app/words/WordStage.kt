package tech.kelma.app.words

/**
 * A word's state (KelmaSync's ids): the four card stages, as Kelma Review names a card's (CardStages), or ignored.
 */
internal enum class WordStage(val id: String) {
    Unreviewed("unreviewed"),
    InReview("inreview"),
    Memorizing("memorizing"),
    Stable("stable"),
    Ignored("ignored"),
    ;

    companion object {
        fun of(id: String?): WordStage? = entries.firstOrNull { it.id == id }

        /** The four card stages in order (ignored is no stage). */
        val Stages: List<WordStage> = listOf(Unreviewed, InReview, Memorizing, Stable)
    }
}

/** Days between reviews from which a card is stable (the same 21 as CardStages). */
internal const val WordStableIntervalDays = 21

/** A card's stage from its schedule as KelmaSync's card rows give it: phase and days between reviews. */
internal fun cardStage(phase: String?, scheduledDays: Long): WordStage = when {
    phase.isNullOrEmpty() || phase == "new" -> WordStage.Unreviewed
    phase != "review" -> WordStage.InReview
    scheduledDays >= WordStableIntervalDays -> WordStage.Stable
    else -> WordStage.Memorizing
}

/** The further of two stages (unreviewed < in review < memorizing < stable). */
internal fun furtherStage(a: WordStage?, b: WordStage?): WordStage? = when {
    a == null -> b
    b == null -> a
    WordStage.Stages.indexOf(a) >= WordStage.Stages.indexOf(b) -> a
    else -> b
}
