package tech.kelma.app

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Where the reviewer is, as far as the guided review cares. */
internal data class ReviewMoment(
    val cardShown: Boolean,
    val showingAnswer: Boolean,
    /** Cards answered in this review (an undo takes one back). */
    val answered: Int,
    val canUndo: Boolean,
    val complete: Boolean,
)

internal fun ReviewSession.moment(canUndo: Boolean, editing: Boolean): ReviewMoment = ReviewMoment(
    cardShown = currentCard != null && !editing,
    showingAnswer = showingAnswer,
    answered = reviewedCount,
    canUndo = canUndo,
    complete = isComplete,
)

/** The assistant step comes after a few answers, or when the deck is done. */
internal const val GuidedReviewAssistantAfter = 5

/** Whether this step's coach mark fits what the reviewer shows: each one explains what is on screen. */
internal fun TourStep.showsAt(moment: ReviewMoment): Boolean {
    val question = moment.cardShown && !moment.showingAnswer
    return when (this) {
        TourStep.Reveal -> question
        TourStep.Rate -> moment.cardShown && moment.showingAnswer
        TourStep.Due -> question && moment.answered >= 1
        TourStep.Undo -> question && moment.canUndo
        TourStep.Assistant -> moment.complete || (question && moment.answered >= GuidedReviewAssistantAfter)
    }
}

/**
 * Whether the learner did what a shown step explains: revealed, rated, or undid (Due and Assistant end with a
 * button). [shown] is the moment the step appeared.
 */
internal fun TourStep.doneAt(moment: ReviewMoment, shown: ReviewMoment): Boolean = when (this) {
    TourStep.Reveal -> moment.showingAnswer
    TourStep.Rate -> moment.answered > shown.answered
    TourStep.Undo -> moment.answered < shown.answered
    TourStep.Due, TourStep.Assistant -> false
}

internal val TourStep.title: String
    get() = when (this) {
        TourStep.Reveal -> "Recall, then reveal"
        TourStep.Rate -> "How well did you remember?"
        TourStep.Due -> "What's due"
        TourStep.Undo -> "Changed your mind?"
        TourStep.Assistant -> "Try asking the assistant"
    }

internal fun TourStep.text(desktop: Boolean): String = when (this) {
    TourStep.Reveal -> "Think of the answer first. Then " +
        (if (desktop) "press Space or click Show Answer" else "tap Show answer") + " to check yourself."
    TourStep.Rate -> "Forgot if you didn't recall it: it comes back in a few minutes. Slow, Normal or Quick if you " +
        "remembered; each button shows when the card comes back."
    TourStep.Due -> "What's left today, by stage: unreviewed (blue), in review (orange), memorizing (violet) and " +
        "stable (green). A card is due when its day comes, just before you'd forget it."
    TourStep.Undo -> "Undo takes back your last answer, so you can rate that card again."
    TourStep.Assistant -> "It can explain this card, fix it in place, or add a picture or speech. Nothing " +
        "changes until you Apply."
}

/** The guided review's coach mark in the reviewer: its step and what its buttons do. */
internal class GuidedReviewMark(
    val step: TourStep,
    val onNext: () -> Unit,
    val onSkip: () -> Unit,
    val onAskAssistant: (() -> Unit)?,
)

/** The coach mark the reviewer shows now (controls ring themselves with [coachTarget]). */
internal val LocalGuidedReview = compositionLocalOf<GuidedReviewMark?> { null }

/**
 * The guided first review on the real reviewer: the step it is at, when what is on screen fits it. A step the
 * learner acts on (reveal, rate, undo) is done when they do it; the others have a button. Never blocks: the
 * reviewer works as usual and Skip ends the tour (Help starts it again).
 */
@Composable
internal fun rememberGuidedReview(moment: ReviewMoment, openAssistant: (() -> Unit)?): GuidedReviewMark? {
    val onboarding = LocalOnboarding.current ?: return null
    val step = onboarding.state.tourStep ?: return null
    val visible = step.showsAt(moment)
    var shownAt by remember(step) { mutableStateOf<ReviewMoment?>(null) }
    LaunchedEffect(step, visible) { if (visible && shownAt == null) shownAt = moment }
    LaunchedEffect(step, moment, shownAt) {
        val shown = shownAt ?: return@LaunchedEffect
        if (step.doneAt(moment, shown)) onboarding.completeTourStep(step)
    }
    if (!visible) return null
    return GuidedReviewMark(
        step = step,
        onNext = { onboarding.completeTourStep(step) },
        onSkip = onboarding::skipTour,
        onAskAssistant = openAssistant?.let { open ->
            {
                onboarding.completeTourStep(TourStep.Assistant)
                open()
            }
        },
    )
}

/** The coach mark: which step of five, what to do, and Skip / Next (or Ask the assistant at the end). */
@Composable
internal fun GuidedReviewCoach(mark: GuidedReviewMark, modifier: Modifier = Modifier, desktop: Boolean = isDesktopApp) {
    val step = mark.step
    OnboardingCard(
        title = step.title,
        text = step.text(desktop),
        eyebrow = "Guided review · ${step.ordinal + 1} of ${TourStep.entries.size}",
        modifier = modifier.testTag("guided-review-${step.key}"),
    ) {
        if (step != TourStep.Assistant) {
            CoachButton("Skip tour", "guided-review-skip", muted = true, onClick = mark.onSkip)
        }
        when (step) {
            TourStep.Reveal, TourStep.Rate -> Unit
            TourStep.Due, TourStep.Undo -> CoachButton("Next", "guided-review-next", onClick = mark.onNext)
            TourStep.Assistant -> {
                CoachButton("Done", "guided-review-next", muted = true, onClick = mark.onNext)
                mark.onAskAssistant?.let { CoachButton("Ask the assistant", "guided-review-ask", onClick = it) }
            }
        }
    }
}

@Composable
private fun CoachButton(label: String, tag: String, muted: Boolean = false, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
        Text(
            label,
            color = if (muted) onboardingSecondary() else onboardingAccent(),
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
        )
    }
}

/**
 * What the reviewer says about the card on screen: the guided review's coach mark while it runs, otherwise the
 * first-time tip for a typed answer, for the answer buttons (on the first answer shown after the tour, which
 * explains them itself) or for maths.
 */
@Composable
internal fun ReviewGuidance(card: ReviewCard, showingAnswer: Boolean, desktop: Boolean, modifier: Modifier = Modifier) {
    val mark = LocalGuidedReview.current
    val touring = LocalOnboarding.current?.state?.tourOn == true
    when {
        mark != null -> GuidedReviewCoach(mark, modifier, desktop)
        card.typeAnswer != null && !showingAnswer -> KelmaTip(Tip.TypedAnswer, modifier)
        showingAnswer && !touring -> KelmaTip(Tip.AnswerButtons, modifier)
        CardMath.contains(card.frontHtml ?: card.front) -> KelmaTip(Tip.Maths, modifier)
    }
}

/** Rings this control while the guided review's coach mark points at [step]; it draws outside, so nothing moves. */
internal fun Modifier.coachTarget(step: TourStep): Modifier = composed {
    if (LocalGuidedReview.current?.step != step) return@composed this
    val color = onboardingAccent()
    drawWithContent {
        drawContent()
        val inset = 4.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(-inset, -inset),
            size = Size(size.width + 2 * inset, size.height + 2 * inset),
            cornerRadius = CornerRadius(14.dp.toPx() + inset),
            style = Stroke(width = 2.dp.toPx()),
        )
    }
}
