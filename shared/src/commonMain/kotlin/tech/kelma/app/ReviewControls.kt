package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
        // The deck to go back to, at the start of the bar as on every phone screen (MobileTopBar's back arrow).
        TextButton(
            onClick = onBack,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 4.dp, end = 12.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = null,
                modifier = Modifier.padding(end = 8.dp).size(22.dp),
                tint = KelmaColors.TextPrimary,
            )
            Text(
                text = deck.name,
                color = KelmaColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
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
        TodayCapsule(deck.today, Modifier.coachTarget(TourStep.Due).testTag("review-today"))
    }
}

/** Today's cards by stage, as on the deck list: one capsule of four numbers in the stage colours. */
@Composable
private fun TodayCapsule(today: CardStageCounts, modifier: Modifier) {
    Surface(modifier = modifier, color = KelmaColors.SurfaceHigh, shape = kelmaRounded(999.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CardStage.entries.forEach { stage ->
                Text(
                    text = today[stage].toString(),
                    color = if (today[stage] == 0) KelmaColors.TextMuted else stage.color,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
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
                    desktop = true,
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
            modifier = Modifier.height(23.dp).align(Alignment.Center).coachTarget(TourStep.Due).testTag("review-today"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Today's cards by stage, as on the deck list.
            CardStage.entries.forEachIndexed { index, stage ->
                if (index > 0) Text(" + ", color = KelmaDesktopColors.TextMuted, fontSize = 12.sp)
                FooterCount(deck.today[stage], stage.color)
            }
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
            DesktopUtilityButton(
                label = "Undo",
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp).coachTarget(TourStep.Undo),
                width = 84.dp,
                enabled = canUndo,
                onClick = onUndo,
            )
            // The answer controls stay centred between the side buttons, so they shrink rather than overlap
            // when the assistant panel narrows the card.
            Box(
                Modifier.fillMaxWidth().padding(horizontal = if (assistantPanel != null) 212.dp else 116.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (showingAnswer) {
                    AnswerButtons(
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

/** The round timer and the finished-cards count (the deck's day done beside it), each shown when its option is on. */
@Composable
private fun RoundStatus(
    spec: AnswerTimerSpec,
    desktop: Boolean,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        spec.roundStartedAtMillis?.let { ReviewRoundTimer(startedAtMillis = it, color = color, fontSize = fontSize) }
        spec.finishedCards?.let { finished ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                ReviewFinishedCount(count = finished, color = color, fontSize = fontSize)
                spec.dayShare?.let { ReviewDayDone(share = it, desktop = desktop, fontSize = fontSize) }
            }
        }
    }
}

@Composable
private fun FooterCount(value: Int, color: Color) {
    Text(
        value.toString(),
        color = if (value == 0) KelmaDesktopColors.TextMuted else color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
    )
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
                RoundStatus(spec = it, desktop = false, color = KelmaColors.TextPrimary, fontSize = 16.sp)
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
                    "Tap card: left = ${Rating.Again.label} · right = ${Rating.Good.label}",
                    modifier = Modifier.padding(bottom = 8.dp),
                    color = KelmaColors.TextMuted,
                    fontSize = 12.sp,
                )
                AnswerButtons(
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
    // The Kelma scheme's is the sites' green bevel: the screen's one green action.
    if (kelmaLook) {
        Button(
            modifier = Modifier.fillMaxWidth().height(52.dp).coachTarget(TourStep.Reveal),
            onClick = onReveal,
        ) { Text("Show answer", fontSize = 17.sp) }
        return
    }
    Button(
        modifier = Modifier.fillMaxWidth().height(56.dp).coachTarget(TourStep.Reveal),
        colors = ButtonDefaults.buttonColors(
            containerColor = KelmaColors.Surface,
            contentColor = KelmaColors.GoldSoft,
        ),
        border = BorderStroke(1.dp, KelmaColors.SurfaceBorder),
        shape = kelmaRounded(14.dp),
        onClick = onReveal,
    ) {
        Text("Show answer", fontWeight = FontWeight.ExtraBold)
    }
}

private const val DimmedControlsAlpha = 0.45f
