package tech.kelma.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Every row keeps this column, so a subdeck's name always sits to the right of its parent's.
internal val MobileDeckDisclosureWidth = 32.dp

private val MobileDeckRowHeight = 48.dp

@Composable
internal fun MobileDeckRow(
    deck: DeckSummary,
    streak: ReviewStreak? = null,
    depth: Int = 0,
    hasChildren: Boolean = false,
    isCollapsed: Boolean = false,
    onToggleCollapsed: () -> Unit = {},
    onClick: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MobileDeckRowHeight)
                .clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The sync marks form one column; the subdeck arrow and indent sit with the name.
                DeckSyncBadgeSlot(deck.pendingChanges)
                Spacer(Modifier.width((depth * 16).dp))
                if (hasChildren) {
                    DeckDisclosure(deck.name, isCollapsed, onToggleCollapsed)
                } else {
                    Spacer(Modifier.width(MobileDeckDisclosureWidth))
                }
                Text(
                    text = deck.name.substringAfterLast("::"),
                    modifier = Modifier.weight(1f),
                    color = KelmaColors.TextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(Modifier.width(MobileDeckStreakColumns.done), contentAlignment = Alignment.Center) {
                DeckDayDone(streak, desktop = false, deckId = deck.id)
            }
            Box(Modifier.width(MobileDeckStreakColumns.streak), contentAlignment = Alignment.Center) {
                DeckStreakMark(streak, desktop = false, deckId = deck.id)
            }
            DeckTodayCount(deck, desktop = false, MobileDeckTodayWidth, MobileDeckRowHeight)
        }
        HorizontalDivider(color = KelmaColors.Hairline)
    }
}

/** A small, muted chevron that turns to show whether a deck's subdecks are open. */
@Composable
private fun DeckDisclosure(deckName: String, isCollapsed: Boolean, onToggle: () -> Unit) {
    val open = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -90f else 90f
    val rotation by animateFloatAsState(if (isCollapsed) 0f else open, label = "deck-disclosure")
    Box(
        modifier = Modifier
            .width(MobileDeckDisclosureWidth)
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = if (isCollapsed) "Expand deck $deckName" else "Collapse deck $deckName",
            modifier = Modifier.size(18.dp).rotate(rotation),
            tint = KelmaColors.TextMuted,
        )
    }
}
