package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Desktop's All Cards column: the deck's cards by stage. Phones show only Today, to keep their rows roomy. */
internal val DesktopDeckCardsWidth = 104.dp
internal val DesktopDeckTodayWidth = 52.dp
internal val MobileDeckTodayWidth = 44.dp

private val Figures = TextStyle(fontFeatureSettings = "tnum")

/** What a deck's Today column says, for screen readers. */
internal fun deckTodayDescription(deck: DeckSummary): String = when {
    deck.toStudy > 0 -> "${deck.toStudy} today: ${deck.today.spoken()}"
    deck.stages.total > 0 -> "Done for today"
    else -> "No cards"
}

/** All the deck's cards by stage as one thin bar; hovering it shows how many are at each stage. */
@Composable
internal fun DeckCardsBar(deck: DeckSummary, height: Dp) {
    StageBreakdownTooltip(deck.stages, desktop = true, enabled = deck.stages.total > 0) {
        // The whole row's height answers the pointer, not just the 6 dp bar.
        Box(
            Modifier.size(DesktopDeckCardsWidth, height)
                .testTag("deck-cards-${deck.id}")
                .clearAndSetSemantics { contentDescription = "All cards: ${deck.stages.spoken()}" },
            contentAlignment = Alignment.Center,
        ) {
            CardStageBar(deck.stages, KelmaDesktopColors.Border, 6.dp, Modifier.fillMaxWidth())
        }
    }
}

/**
 * The cards left today, or a check once today is done. Hovering it (on phones, touching and holding) shows how
 * many of today's cards are at each stage, in their colours; they add up to the count.
 */
@Composable
internal fun DeckTodayCount(deck: DeckSummary, desktop: Boolean, width: Dp, height: Dp) {
    StageBreakdownTooltip(deck.today, desktop, enabled = deck.toStudy > 0) {
        Box(
            Modifier.size(width, height)
                .testTag("deck-today-${deck.id}")
                .clearAndSetSemantics { contentDescription = deckTodayDescription(deck) },
            contentAlignment = Alignment.Center,
        ) {
            DeckToday(deck, desktop)
        }
    }
}

@Composable
private fun DeckToday(deck: DeckSummary, desktop: Boolean) {
    when {
        deck.toStudy > 0 -> Text(
            text = deck.toStudy.toString(),
            color = if (desktop) KelmaDesktopColors.TextPrimary else KelmaColors.TextPrimary,
            fontSize = if (desktop) 15.sp else 16.sp,
            fontWeight = FontWeight.SemiBold,
            style = Figures,
        )
        deck.stages.total > 0 -> Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = CardStage.Stable.color,
        )
        else -> Text(
            text = "–",
            color = if (desktop) KelmaDesktopColors.TextMuted else KelmaColors.TextMuted,
            fontSize = 15.sp,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StageBreakdownTooltip(
    counts: CardStageCounts,
    desktop: Boolean,
    enabled: Boolean,
    anchor: @Composable () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { StageBreakdown(counts, desktop) },
        state = rememberTooltipState(),
        enableUserInput = enabled,
        content = anchor,
    )
}

/** Cards by stage, one line each: the stage's dot, its name, and how many in its colour. */
@Composable
internal fun StageBreakdown(counts: CardStageCounts, desktop: Boolean, modifier: Modifier = Modifier) {
    val muted = if (desktop) KelmaDesktopColors.TextMuted else KelmaColors.TextMuted
    Surface(
        modifier = modifier.testTag("stage-breakdown"),
        shape = RoundedCornerShape(12.dp),
        color = if (desktop) KelmaDesktopColors.SurfaceHigh else KelmaColors.SurfaceHigh,
        border = BorderStroke(1.dp, if (desktop) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder),
        shadowElevation = 8.dp,
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CardStage.entries.forEach { stage ->
                val count = counts[stage]
                StageLine(stage.label, count, stage.color, if (count == 0) muted else stage.color, desktop)
            }
            if (counts.suspended > 0) StageLine("Suspended", counts.suspended, muted, muted, desktop)
        }
    }
}

@Composable
private fun StageLine(label: String, count: Int, dot: Color, figure: Color, desktop: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Text(
            label,
            Modifier.padding(start = 9.dp).width(92.dp),
            color = if (desktop) KelmaDesktopColors.TextSecondary else KelmaColors.TextSecondary,
            fontSize = 13.sp,
        )
        Text(
            groupedCount(count),
            Modifier.width(40.dp),
            color = figure,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            style = Figures,
        )
    }
}
