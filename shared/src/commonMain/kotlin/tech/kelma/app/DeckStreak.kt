package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.LocalFireDepartment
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Kelma's blue flame: the colour of Kelma Immersion's review streak. */
internal val StreakBlue = Color(0xFF3B82F6)

/** Kelma Immersion's colour for streak freezes. */
private val FreezeCyan = Color(0xFF22D3EE)

private val Figures = TextStyle(fontFeatureSettings = "tnum")

/** The flame burns once today counts (or there is nothing to do today); it waits, dim, until then. */
private val ReviewStreak.lit: Boolean get() = todayDone || today == StreakDay.Rest

/** What today needs, in a few words. */
internal fun ReviewStreak.todayWords(): String = when {
    todayDone -> "Done today"
    today == StreakDay.Rest -> "Nothing due today"
    else -> "Finish today's cards to keep it"
}

/** For screen readers: "12-day streak, done today". */
internal fun ReviewStreak.spoken(): String = "$current-day streak, ${todayWords().lowercase()}"

/**
 * A deck's streak (the blue flame): its days, lit once today counts. Nothing shows without a streak. Hovering it
 * (on phones, touching and holding) shows the best, the freezes held and what today needs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeckStreakMark(streak: ReviewStreak?, desktop: Boolean, deckId: String) {
    if (streak == null || streak.current <= 0) return
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { StreakCard(streak, desktop) },
        state = rememberTooltipState(),
    ) {
        Row(
            modifier = Modifier
                .testTag("deck-streak-$deckId")
                .clearAndSetSemantics { contentDescription = streak.spoken() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                Icons.Rounded.LocalFireDepartment,
                contentDescription = null,
                modifier = Modifier.size(if (desktop) 16.dp else 15.dp),
                tint = if (streak.lit) StreakBlue else StreakBlue.copy(alpha = 0.4f),
            )
            Text(
                streak.current.toString(),
                color = when {
                    !streak.lit -> if (desktop) KelmaDesktopColors.TextMuted else KelmaColors.TextMuted
                    desktop -> KelmaDesktopColors.TextPrimary
                    else -> KelmaColors.TextPrimary
                },
                fontSize = if (desktop) 14.sp else 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = Figures,
            )
        }
    }
}

/** The streak's details: its days, the best, the freezes held, and what today needs. */
@Composable
private fun StreakCard(streak: ReviewStreak, desktop: Boolean) {
    val secondary = if (desktop) KelmaDesktopColors.TextSecondary else KelmaColors.TextSecondary
    Surface(
        modifier = Modifier.testTag("streak-card"),
        shape = RoundedCornerShape(12.dp),
        color = if (desktop) KelmaDesktopColors.SurfaceHigh else KelmaColors.SurfaceHigh,
        border = BorderStroke(1.dp, if (desktop) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder),
        shadowElevation = 8.dp,
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LocalFireDepartment, null, Modifier.size(18.dp), tint = StreakBlue)
                Text(
                    countOf(streak.current, "day"),
                    Modifier.padding(start = 6.dp),
                    color = if (desktop) KelmaDesktopColors.TextPrimary else KelmaColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text("Best: ${countOf(streak.best, "day")}", color = secondary, fontSize = 13.sp)
            if (streak.freezes > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AcUnit, null, Modifier.size(13.dp), tint = FreezeCyan)
                    Text(
                        countOf(streak.freezes, "freeze"),
                        Modifier.padding(start = 5.dp),
                        color = FreezeCyan,
                        fontSize = 13.sp,
                    )
                }
            }
            Text(streak.todayWords(), color = secondary, fontSize = 13.sp)
        }
    }
}
