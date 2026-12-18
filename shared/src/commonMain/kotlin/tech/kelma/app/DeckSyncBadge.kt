package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The deck lists' first column: each row's sync mark (the header's ⚙ above them). */
internal val DeckSyncBadgeSlotWidth = 36.dp

@Composable
internal fun DeckSyncBadgeSlot(
    changes: PendingDeckChanges,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.widthIn(min = DeckSyncBadgeSlotWidth),
        contentAlignment = Alignment.Center,
    ) {
        // Only what is waiting to sync, and only with an account: a synced deck, or a collection kept without
        // KelmaSync (sync is optional), leaves the column empty.
        if (LocalDeckSyncMarks.current && (changes.added > 0 || changes.changed > 0)) DeckSyncBadge(changes)
    }
}

/** Whether the deck lists show sync marks: while signed in to KelmaSync (the deck list provides it). */
internal val LocalDeckSyncMarks = staticCompositionLocalOf { true }

/** What the badge means, for its tooltip and screen readers: "+1 ~2" alone explains nothing. */
internal fun deckSyncBadgeDescription(changes: PendingDeckChanges): String {
    val parts = buildList {
        if (changes.added > 0) add("${changes.added} new")
        if (changes.changed > 0) add("${changes.changed} changed")
    }
    if (parts.isEmpty()) return "No changes waiting to sync"
    val cards = if (changes.added + changes.changed == 1) "card" else "cards"
    return "${parts.joinToString(" and ")} $cards waiting to sync"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeckSyncBadge(
    changes: PendingDeckChanges,
    modifier: Modifier = Modifier,
) {
    val description = deckSyncBadgeDescription(changes)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(description) } },
        state = rememberTooltipState(),
    ) {
        DeckSyncBadgeMark(changes, modifier.semantics { contentDescription = description })
    }
}

@Composable
private fun DeckSyncBadgeMark(changes: PendingDeckChanges, modifier: Modifier) {
    val synced = changes.added == 0 && changes.changed == 0
    val label = buildList {
        if (changes.added > 0) add("+${changes.added}")
        if (changes.changed > 0) add("~${changes.changed}")
    }.joinToString(" ")
    val pendingWidth = (label.length * 6 + 10).coerceIn(32, 64).dp
    // Green is for the one action: the Kelma scheme draws these marks in quiet ink.
    val mark = if (kelmaLook) KelmaDesktopColors.TextSecondary else KelmaDesktopColors.Accent
    Surface(
        modifier = modifier.then(
            Modifier.size(
                width = if (synced) 22.dp else pendingWidth,
                height = 20.dp,
            ),
        ),
        color = Color.Transparent,
        shape = kelmaRounded(5.dp),
        border = BorderStroke(1.dp, if (kelmaLook) KelmaDesktopColors.Border else mark),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = if (synced) 0.dp else 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (synced) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = mark,
                )
            } else {
                Text(
                    text = label,
                    modifier = Modifier.offset(y = (-1).dp),
                    color = mark,
                    fontSize = 10.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}
