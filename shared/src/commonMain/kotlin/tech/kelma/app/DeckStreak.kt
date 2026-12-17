package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Kelma's blue flame: the colour of Kelma Immersion's review streak. */
internal val StreakBlue = Color(0xFF3B82F6)

/** Kelma Immersion's colour for streak freezes (deeper on the Kelma scheme's light paper). */
private val FreezeCyan: Color get() = if (KelmaColorSchemeState.light) Color(0xFF0891B2) else Color(0xFF22D3EE)

private val Figures = TextStyle(fontFeatureSettings = "tnum")

/** The flame burns once today counts (or there is nothing to do today); it waits, dim, until then. */
internal val ReviewStreak.lit: Boolean get() = todayDone || today == StreakDay.Rest

/** What today needs, in a few words. */
internal fun ReviewStreak.todayWords(): String = when {
    todayDone -> "Done today"
    today == StreakDay.Rest -> "Nothing due today"
    else -> "Finish today's cards to keep it"
}

/** For screen readers: "12-day streak, done today". */
internal fun ReviewStreak.spoken(): String = "$current-day streak, ${todayWords().lowercase()}"

/** "62%" of today done. */
internal fun ReviewStreak.todayPercent(): String? = todayShare?.let { "${(it * 100).toInt()}%" }

/** The deck list's Done and Streak columns; their marks keep fixed places, so they line up row to row. */
internal class DeckStreakColumns(val done: Dp, val streak: Dp)

internal val DesktopDeckStreakColumns = DeckStreakColumns(done = 64.dp, streak = 64.dp)
internal val MobileDeckStreakColumns = DeckStreakColumns(done = 56.dp, streak = 58.dp)

/**
 * How much of today a deck has done: a ring that fills, and the share while the day is under way. Nothing before
 * the day starts (Today's count says it) and a closed ring once it counts (Today shows the check).
 */
@Composable
internal fun DeckDayDone(streak: ReviewStreak?, desktop: Boolean, deckId: String) {
    val share = streak?.todayShare ?: return
    if (share <= 0f) return
    val description = if (streak.todayDone) "Today done" else "${streak.todayPercent()} of today done"
    Row(
        modifier = Modifier.testTag("deck-done-$deckId").clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DayRing(
            share = share,
            size = if (desktop) 14.dp else 15.dp,
            track = if (desktop) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder,
        )
        Text(
            if (streak.todayDone) "" else streak.todayPercent().orEmpty(),
            modifier = Modifier.padding(start = 5.dp).width(if (desktop) 32.dp else 30.dp),
            color = if (desktop) KelmaDesktopColors.TextSecondary else KelmaColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            style = Figures,
        )
    }
}

/** A ring that fills clockwise from the top with [share] (0 to 1) of the day. */
@Composable
internal fun DayRing(share: Float, size: Dp, track: Color) {
    Canvas(Modifier.size(size)) {
        val stroke = 2.dp.toPx()
        val inset = Offset(stroke / 2, stroke / 2)
        val arc = Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(track, 0f, 360f, false, inset, arc, style = Stroke(stroke))
        val sweep = 360f * share.coerceIn(0f, 1f)
        drawArc(StreakBlue, -90f, sweep, false, inset, arc, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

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
        ) {
            Icon(
                Icons.Rounded.LocalFireDepartment,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = if (streak.lit) StreakBlue else StreakBlue.copy(alpha = 0.4f),
            )
            Text(
                streak.current.toString(),
                // Room for three figures, so 100+ days stay on one line.
                modifier = Modifier.padding(start = 3.dp).width(if (desktop) 32.dp else 30.dp),
                maxLines = 1,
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
