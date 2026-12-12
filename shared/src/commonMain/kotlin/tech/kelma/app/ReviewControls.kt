package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ReviewHeader(
    deck: DeckSummary,
    undoEnabled: Boolean,
    moreEnabled: Boolean = false,
    currentFlag: Int = 0,
    currentNoteMarked: Boolean = false,
    onBack: () -> Unit,
    onUndo: () -> Unit,
    onMenuCommand: (ReviewMenuCommand) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var moreExpanded by remember(deck.id) { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack, modifier = Modifier.weight(1f)) {
            Text(
                text = "‹",
                color = KelmaColors.GoldSoft,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = deck.name,
                color = KelmaColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LocalReviewAssistantPanel.current?.let {
            Box(Modifier.coachTarget(TourStep.Assistant)) { MobileReviewAssistantButton(it) }
        }
        IconButton(onClick = onUndo, enabled = undoEnabled, modifier = Modifier.coachTarget(TourStep.Undo)) {
            Icon(
                Icons.AutoMirrored.Rounded.Undo,
                contentDescription = "Undo last review",
                tint = if (undoEnabled) KelmaColors.GoldSoft else KelmaColors.TextMuted,
            )
        }
        Box {
            IconButton(
                onClick = { moreExpanded = true },
                enabled = moreEnabled,
                modifier = Modifier.testTag("mobile-review-more-button"),
            ) {
                Icon(
                    Icons.Rounded.MoreVert,
                    contentDescription = "Card options",
                    tint = if (moreEnabled) KelmaColors.GoldSoft else KelmaColors.TextMuted,
                )
            }
            MobileReviewMoreMenu(
                expanded = moreExpanded && moreEnabled,
                currentFlag = currentFlag,
                currentNoteMarked = currentNoteMarked,
                onDismiss = { moreExpanded = false },
                onCommand = onMenuCommand,
            )
        }
        Row(Modifier.coachTarget(TourStep.Due), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            CountPill(deck.newCount, KelmaColors.NewCard)
            CountPill(deck.learningCount, KelmaColors.Bad)
            CountPill(deck.dueCount, KelmaColors.Good)
        }
    }
}

@Composable
private fun CountPill(value: Int, color: Color) {
    Surface(
        color = color.copy(alpha = 0.12f),
        contentColor = color,
        shape = RoundedCornerShape(999.dp),
    ) {
        Text(
            text = value.toString(),
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
internal fun DesktopReviewFooter(
    deck: DeckSummary,
    showingAnswer: Boolean,
    savingReview: Boolean,
    canUndo: Boolean,
    ratingIntervals: Map<Rating, String>,
    answerTimer: AnswerTimerSpec? = null,
    cardFlag: Int = 0,
    noteMarked: Boolean = false,
    autoAdvanceEnabled: Boolean = false,
    /** The key shown on Show Answer: Enter while a typed-answer box holds the keyboard. */
    revealShortcut: String = "Space",
    onReveal: () -> Unit,
    onRate: (Rating) -> Unit,
    onUndo: () -> Unit,
    moreExpanded: Boolean = false,
    onMoreExpandedChange: (Boolean) -> Unit = {},
    onMoreAction: (ReviewMoreAction) -> Unit = {},
    onFlag: (ReviewFlag) -> Unit = {},
) {
    Column(
        modifier = Modifier.fillMaxWidth().height(82.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(23.dp)) {
            answerTimer?.let {
                RoundStatus(
                    spec = it,
                    color = KelmaDesktopColors.TextPrimary,
                    fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp),
                )
            }
            answerTimer?.let {
                ReviewAnswerTimer(
                    startedAtMillis = it.startedAtMillis,
                    maximumMillis = it.maximumMillis,
                    pausedAtMillis = it.pausedAtMillis,
                    color = KelmaDesktopColors.TextPrimary,
                    fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp),
                )
            }
        Row(
            modifier = Modifier.height(23.dp).align(Alignment.Center).coachTarget(TourStep.Due),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FooterCount(deck.newCount, KelmaDesktopColors.New)
            Text(" + ", color = KelmaDesktopColors.TextMuted, fontSize = 12.sp)
            FooterCount(deck.learningCount, KelmaDesktopColors.Learn)
            Text(" + ", color = KelmaDesktopColors.TextMuted, fontSize = 12.sp)
            FooterCount(deck.dueCount, KelmaDesktopColors.Due)
            if (cardFlag in 1..7) {
                Text(
                    "⚑",
                    modifier = Modifier.padding(start = 8.dp),
                    color = reviewFlagColor(cardFlag),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        }
        val assistantPanel = LocalReviewAssistantPanel.current
        // While an answer is saved the controls stay as they are (the reviewer ignores them meanwhile); only a
        // wait long enough to notice dims them.
        val dimmed = rememberLingeringBusy(savingReview)
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f).alpha(if (dimmed) DimmedControlsAlpha else 1f),
            contentAlignment = Alignment.Center,
        ) {
            if (canUndo) {
                DesktopUtilityButton(
                    label = "Undo",
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp).coachTarget(TourStep.Undo),
                    width = 84.dp,
                    onClick = onUndo,
                )
            }
            // The answer controls stay centred between the side buttons, so they shrink rather than overlap
            // when the assistant panel narrows the card.
            Box(
                Modifier.fillMaxWidth().padding(horizontal = if (assistantPanel != null) 212.dp else 116.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (showingAnswer) {
                    RatingButtons(
                        desktopLayout = true,
                        ratingIntervals = ratingIntervals,
                        onRate = onRate,
                    )
                } else {
                    DesktopGoldButton(
                        "Show Answer",
                        width = 300.dp,
                        height = 40.dp,
                        modifier = Modifier.focusProperties { canFocus = false }.coachTarget(TourStep.Reveal),
                        shortcut = revealShortcut,
                        onClick = onReveal,
                    )
                }
            }
            Row(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                assistantPanel?.let { Box(Modifier.coachTarget(TourStep.Assistant)) { DesktopReviewAssistantButton(it) } }
                Box {
                DesktopUtilityButton(
                    label = "More",
                    width = 84.dp,
                    showMenuArrow = true,
                    onClick = { onMoreExpandedChange(true) },
                )
                DesktopReviewMoreMenu(
                    expanded = moreExpanded,
                    onDismiss = { onMoreExpandedChange(false) },
                    onAction = { action ->
                        onMoreExpandedChange(false)
                        onMoreAction(action)
                    },
                    currentFlag = cardFlag,
                    currentNoteMarked = noteMarked,
                    autoAdvanceEnabled = autoAdvanceEnabled,
                    onFlag = { flag ->
                        onMoreExpandedChange(false)
                        onFlag(flag)
                    },
                )
                }
            }
        }
    }
}

/** The round timer and the finished-cards count, each shown when its option is on. */
@Composable
private fun RoundStatus(spec: AnswerTimerSpec, color: Color, fontSize: TextUnit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        spec.roundStartedAtMillis?.let { ReviewRoundTimer(startedAtMillis = it, color = color, fontSize = fontSize) }
        spec.finishedCards?.let { ReviewFinishedCount(count = it, color = color, fontSize = fontSize) }
    }
}

@Composable
private fun FooterCount(value: Int, color: Color) {
    Text(value.toString(), color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
}

@Composable
internal fun MobileReviewControls(
    showingAnswer: Boolean,
    savingReview: Boolean,
    ratingIntervals: Map<Rating, String>,
    answerTimer: AnswerTimerSpec? = null,
    onReveal: () -> Unit,
    onRate: (Rating) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        answerTimer?.let {
            // The review round's time and finished cards on the left, the current card's time on the right.
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundStatus(spec = it, color = KelmaColors.TextPrimary, fontSize = 16.sp)
                Spacer(Modifier.weight(1f))
                ReviewAnswerTimer(
                    startedAtMillis = it.startedAtMillis,
                    maximumMillis = it.maximumMillis,
                    pausedAtMillis = it.pausedAtMillis,
                    color = KelmaColors.TextPrimary,
                    fontSize = 16.sp,
                )
            }
        }
        // One slot for both sides: it is always as tall as the ratings, so revealing the answer or moving to the
        // next card never resizes the card above it.
        val dimmed = rememberLingeringBusy(savingReview)
        Box(
            modifier = Modifier.fillMaxWidth().alpha(if (dimmed) DimmedControlsAlpha else 1f),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().reserveSpace(shown = showingAnswer),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Tap card: left = Again · right = Good",
                    modifier = Modifier.padding(bottom = 8.dp),
                    color = KelmaColors.TextMuted,
                    fontSize = 12.sp,
                )
                RatingButtons(
                    desktopLayout = false,
                    ratingIntervals = ratingIntervals,
                    onRate = onRate,
                )
            }
            if (!showingAnswer) ShowAnswerButton(onReveal)
        }
    }
}

@Composable
private fun ShowAnswerButton(onReveal: () -> Unit) {
    Button(
        modifier = Modifier.fillMaxWidth().height(56.dp).coachTarget(TourStep.Reveal),
        colors = ButtonDefaults.buttonColors(
            containerColor = KelmaColors.Surface,
            contentColor = KelmaColors.GoldSoft,
        ),
        border = BorderStroke(1.dp, KelmaColors.SurfaceBorder),
        shape = RoundedCornerShape(14.dp),
        onClick = onReveal,
    ) {
        Text("Show answer", fontWeight = FontWeight.ExtraBold)
    }
}

private const val DimmedControlsAlpha = 0.45f

@Composable
private fun RatingButtons(
    desktopLayout: Boolean,
    ratingIntervals: Map<Rating, String>,
    onRate: (Rating) -> Unit,
) {
    Row(
        modifier = Modifier
            .widthIn(max = if (desktopLayout) 620.dp else 640.dp)
            .fillMaxWidth()
            .coachTarget(TourStep.Rate),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Rating.entries.forEach { rating ->
            val colors = ratingButtonColors(rating)
            Button(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (desktopLayout) {
                            Modifier
                                .focusProperties { canFocus = false }
                                .pointerHoverIcon(PointerIcon.Hand)
                        } else {
                            Modifier
                        },
                    ),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.container,
                    contentColor = colors.content,
                ),
                border = BorderStroke(1.dp, colors.border),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(
                    horizontal = if (desktopLayout) 16.dp else 6.dp,
                    vertical = if (desktopLayout) 8.dp else 12.dp,
                ),
                onClick = { onRate(rating) },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // The interval line is always laid out (a no-break space until the answer side has intervals),
                    // so every button keeps one height. An empty string can measure shorter than a line of text.
                    Text(
                        ratingIntervals[rating] ?: "\u00A0",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.content.copy(alpha = 0.72f),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (desktopLayout) {
                            Text(
                                (rating.ordinal + 1).toString(),
                                modifier = Modifier.padding(end = 6.dp),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.content.copy(alpha = 0.68f),
                            )
                        }
                        Text(
                            rating.label,
                            fontSize = if (desktopLayout) 14.sp else 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
