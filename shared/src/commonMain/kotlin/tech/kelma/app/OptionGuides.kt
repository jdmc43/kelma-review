package tech.kelma.app

/**
 * Why a learner would change a setting, phrased from what they want, and the value Kelma recommends (its
 * default). The Options screens show [text] under the setting.
 */
data class OptionGuide(val id: String, val why: String, val recommended: String? = null) {
    val text: String get() = if (recommended == null) why else "$why Recommended: $recommended."
}

/**
 * Every deck option and scheduler setting explained. kelma.tech's deck options show the same words: the texts
 * are pinned by the shared fixture `options/option-guides.v1.json` (byte-identical in anki_ai_frontend).
 */
object OptionGuides {
    val NewCardsPerDay = OptionGuide(
        "newCardsPerDay",
        "Raise it to get through a deck sooner; lower it when reviews start to pile up, since every new card " +
            "brings several reviews in the weeks after.",
        "20",
    )
    val MaximumReviewsPerDay = OptionGuide(
        "maximumReviewsPerDay",
        "A ceiling for busy days. Keep it at least ten times your new cards so cards come back on time; " +
            "reviews over the limit wait for the next day.",
        "200",
    )
    val LearningSteps = OptionGuide(
        "learningSteps",
        "How often a new card comes back on its first day. Add a step if new cards haven't stuck yet; keep " +
            "every step under a day so the scheduler plans from there.",
        "1m 10m",
    )
    val RelearningSteps = OptionGuide(
        "relearningSteps",
        "How soon a forgotten card comes back the same day. One short step is usually enough; add another if " +
            "forgotten cards keep slipping.",
        "10m",
    )
    val NewCardGatherOrder = OptionGuide(
        "newCardGatherOrder",
        "Which new cards make it into today. Deck finishes one subdeck before the next; choose a random " +
            "order to learn several subdecks side by side.",
        tech.kelma.app.NewCardGatherOrder.Deck.label,
    )
    val NewCardSortOrder = OptionGuide(
        "newCardSortOrder",
        "The order you see today's new cards in, after gathering chose them. Card type first keeps, say, all " +
            "recognition cards before the reverse ones; random keeps sessions varied.",
        tech.kelma.app.NewCardSortOrder.TemplateThenGather.label,
    )
    val NewReviewMix = OptionGuide(
        "newReviewMix",
        "Where new cards appear in a session. Mixing keeps it varied; after reviews clears what's due first, " +
            "useful when you're short of time.",
        QueueMixOrder.MixWithReviews.label,
    )
    val InterdayLearningMix = OptionGuide(
        "interdayLearningMix",
        "Where cards still being learned from earlier days appear. Show them before reviews if you want them " +
            "while they're fresh.",
        QueueMixOrder.MixWithReviews.label,
    )
    val ReviewSortOrder = OptionGuide(
        "reviewSortOrder",
        "The order of due reviews. With a backlog, ascending retrievability shows the cards you're most likely " +
            "to have forgotten first.",
        tech.kelma.app.ReviewSortOrder.DueDateThenRandom.label,
    )
    val DesiredRetention = OptionGuide(
        "desiredRetention",
        "How likely you want to be to remember a card when it comes back. Raise it before an exam (more " +
            "reviews); lower it when you have too many. Above 95% the work grows very fast.",
        "90%",
    )
    val SchedulerParameters = OptionGuide(
        "schedulerParameters",
        "The memory model the scheduler uses. Keep the defaults until you have a few hundred reviews, then let " +
            "Optimize fit them to your memory.",
    )
    val Scheduler = OptionGuide(
        "scheduler",
        "FSRS-7 is Kelma's scheduler: it plans each card from all its reviews, same-day ones included. Keep its " +
            "default parameters until you have a few hundred reviews, then optimize it.",
        SchedulerAlgorithm.Fsrs7.label,
    )
    val MaximumInterval = OptionGuide(
        "maximumInterval",
        "The longest a card can go without a review. Lower it if everything must stay fresh for a course, " +
            "such as a year for a yearly exam.",
        "36500 days",
    )
    val BuryNewSiblings = OptionGuide(
        "buryNewSiblings",
        "Waits until tomorrow before showing another new card of the same note, so the reverse card doesn't " +
            "give away today's answer.",
        "on",
    )
    val BuryReviewSiblings = OptionGuide(
        "buryReviewSiblings",
        "The same for reviews: one card of a note per day.",
        "on",
    )
    val BuryInterdayLearningSiblings = OptionGuide(
        "buryInterdayLearningSiblings",
        "Also holds back cards of the same note that are still being learned. Turn it on if both sides of a " +
            "word often come up on the same day.",
        "off",
    )
    val Prerequisites = OptionGuide(
        "prerequisites",
        "Hold back cards until the cards they build on are answered correctly. Turn it off to study this deck " +
            "in any order.",
        "on",
    )
    val AutoplayAudio = OptionGuide(
        "autoplayAudio",
        "Plays a card's sound as soon as it appears. Turn it off where you can't listen; the play button still " +
            "works.",
        "on",
    )
    val MaximumAnswerSeconds = OptionGuide(
        "maximumAnswerSeconds",
        "A long pause counts as at most this much time, so a break mid-card doesn't look like a hard card in " +
            "your statistics.",
        "60",
    )
    val ConfirmBeforeUndo = OptionGuide(
        "confirmBeforeUndo",
        "Asks before undoing a rating, so a stray key or tap doesn't take back your last answer.",
        "on",
    )
    val StudyDay = OptionGuide(
        "studyDay",
        "When a new study day starts, for every deck and device. Set it to an hour you're usually asleep, so " +
            "late-night reviews count for the day you did them.",
        "04:00",
    )
    val Presets = OptionGuide(
        "presets",
        "Share these options between decks: change the preset once and every deck using it follows.",
    )

    val all: List<OptionGuide> = listOf(
        NewCardsPerDay, MaximumReviewsPerDay, LearningSteps, RelearningSteps, NewCardGatherOrder, NewCardSortOrder,
        NewReviewMix, InterdayLearningMix, ReviewSortOrder, DesiredRetention, SchedulerParameters, Scheduler,
        MaximumInterval, BuryNewSiblings, BuryReviewSiblings, BuryInterdayLearningSiblings, Prerequisites,
        AutoplayAudio, MaximumAnswerSeconds, ConfirmBeforeUndo, StudyDay, Presets,
    )
}
