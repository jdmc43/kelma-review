package tech.kelma.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt

/**
 * The deck options being edited on the Options screen (desktop and phones): the text and choices as typed, and
 * [options] to validate them into [DeckOptions] for Save, Preview and Apply.
 */
@Stable
internal class DeckOptionsDraft(initial: DeckOptions) {
    var newLimit by mutableStateOf(initial.newCardsPerDay.toString())
    var reviewLimit by mutableStateOf(initial.maximumReviewsPerDay.toString())
    var learningSteps by mutableStateOf(formatMinuteSteps(initial.learningStepsMinutes))
    var relearningSteps by mutableStateOf(formatMinuteSteps(initial.relearningStepsMinutes))
    var autoplay by mutableStateOf(initial.autoplayAudio)
    var answerSeconds by mutableStateOf(initial.maximumAnswerSeconds.toString())
    var confirmBeforeUndo by mutableStateOf(initial.confirmBeforeUndo)
    var retention by mutableStateOf(retentionText(initial.desiredRetention))
    var parameters by mutableStateOf(initial.fsrsParameters.joinToString(", "))
    var schedulerAlgorithm by mutableStateOf(initial.effectiveSchedulerAlgorithm)
    var fsrs7Parameters by mutableStateOf(initial.fsrs7Parameters.joinToString(", "))
    var maximumInterval by mutableStateOf(initial.maximumIntervalDays.toString())
    var newGatherOrder by mutableStateOf(initial.newCardGatherOrder)
    var newSortOrder by mutableStateOf(initial.newCardSortOrder)
    var newMixOrder by mutableStateOf(initial.newReviewMixOrder)
    var interdayMixOrder by mutableStateOf(initial.interdayLearningMixOrder)
    var reviewSortOrder by mutableStateOf(initial.reviewSortOrder)
    var buryNewSiblings by mutableStateOf(initial.buryNewSiblings)
    var buryReviewSiblings by mutableStateOf(initial.buryReviewSiblings)
    var buryInterdaySiblings by mutableStateOf(initial.buryInterdayLearningSiblings)
    var usePrerequisites by mutableStateOf(initial.usePrerequisites)

    /** The draft as options; throws with the reason when a value is out of range or not a number. */
    fun options(): DeckOptions = DeckOptions(
        newCardsPerDay = newLimit.toInt(),
        maximumReviewsPerDay = reviewLimit.toInt(),
        learningStepsMinutes = parseMinuteSteps(learningSteps),
        relearningStepsMinutes = parseMinuteSteps(relearningSteps),
        autoplayAudio = autoplay,
        maximumAnswerSeconds = answerSeconds.toInt(),
        confirmBeforeUndo = confirmBeforeUndo,
        desiredRetention = retention.toDouble() / 100.0,
        fsrsParameters = parameterList(parameters),
        schedulerAlgorithm = schedulerAlgorithm,
        fsrs7Parameters = parameterList(fsrs7Parameters),
        maximumIntervalDays = maximumInterval.toInt(),
        newCardGatherOrder = newGatherOrder,
        newCardSortOrder = newSortOrder,
        newReviewMixOrder = newMixOrder,
        interdayLearningMixOrder = interdayMixOrder,
        reviewSortOrder = reviewSortOrder,
        buryNewSiblings = buryNewSiblings,
        buryReviewSiblings = buryReviewSiblings,
        buryInterdayLearningSiblings = buryInterdaySiblings,
        usePrerequisites = usePrerequisites,
    ).validated()

    private fun parameterList(text: String): List<Double> =
        text.split(Regex("[,\\s]+")).filter(String::isNotBlank).map(String::toDouble)
}

/** "90", "92.5": a retention as a percentage, without the digits an imported preset's float brings (89.99999761581421). */
internal fun retentionText(retention: Double): String {
    val percent = (retention * 10_000).roundToInt() / 100.0
    return if (percent % 1.0 == 0.0) percent.toInt().toString() else percent.toString()
}
