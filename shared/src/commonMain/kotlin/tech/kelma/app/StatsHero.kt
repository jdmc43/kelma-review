package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Records what a composable draws, so it can be saved as a picture: the progress card a learner shares. */
internal class PictureCapture(private val layer: GraphicsLayer) {
    val modifier: Modifier = Modifier.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }

    suspend fun png(): ByteArray = layer.toImageBitmap().encodePng()
}

@Composable
internal fun rememberPictureCapture(): PictureCapture {
    val layer = rememberGraphicsLayer()
    return remember(layer) { PictureCapture(layer) }
}

private val Figures = TextStyle(fontFeatureSettings = "tnum")

/**
 * The progress card at the top of Stats, made to be shared: the streak as the headline, the history in one
 * sentence and four numbers, with Kelma's name and the date, so the saved picture explains itself.
 */
@Composable
internal fun StatsHeroCard(
    stats: StudyStats,
    scope: String,
    date: String,
    colors: StatsColors,
    desktop: Boolean,
    modifier: Modifier,
) {
    val accent = colors.accent
    val surface = colors.surface
    Surface(
        modifier.fillMaxWidth().testTag("stats-hero"),
        color = surface,
        shape = RoundedCornerShape(if (desktop) 20.dp else 22.dp),
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(
            Modifier
                .drawBehind {
                    drawRect(
                        Brush.linearGradient(
                            listOf(accent.copy(alpha = 0.26f), accent.copy(alpha = 0.06f), Color.Transparent),
                            start = Offset.Zero,
                            end = Offset(size.width * 0.9f, size.height * 1.2f),
                        ),
                    )
                }
                .padding(horizontal = if (desktop) 28.dp else 20.dp, vertical = if (desktop) 24.dp else 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(scope, Modifier.weight(1f), color = colors.secondary, fontSize = 13.sp)
                Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                Text(
                    "Kelma Review",
                    Modifier.padding(start = 6.dp),
                    color = colors.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(if (desktop) 18.dp else 14.dp))
            Text(
                statsStreakHeadline(stats),
                color = colors.primary,
                fontSize = if (desktop) 38.sp else 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
            )
            Text(statsStreakDetail(stats), color = colors.secondary, fontSize = if (desktop) 15.sp else 14.sp)
            Spacer(Modifier.height(if (desktop) 22.dp else 18.dp))
            Text(
                statsHistorySentence(stats),
                color = colors.primary,
                fontSize = if (desktop) 18.sp else 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(16.dp))
            val metrics = listOf(
                groupedCount(stats.totalReviews) to "reviews",
                (stats.recallRate?.let(::percent) ?: "—") to "remembered",
                formatStudyDuration(stats.totalStudiedMillis) to "studied",
                groupedCount(stats.graphs.daysStudiedLastYear) to "days studied",
            )
            if (desktop) {
                Row(Modifier.fillMaxWidth()) {
                    metrics.forEach { (value, label) -> Metric(value, label, colors, Modifier.weight(1f)) }
                }
            } else {
                metrics.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        pair.forEach { (value, label) -> Metric(value, label, colors, Modifier.weight(1f)) }
                    }
                }
            }
            Text(
                "$date · kelma.tech",
                Modifier.padding(top = if (desktop) 14.dp else 4.dp),
                color = colors.secondary.copy(alpha = 0.8f),
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun Metric(value: String, label: String, colors: StatsColors, modifier: Modifier) {
    Column(modifier) {
        Text(value, color = colors.primary, fontSize = 24.sp, fontWeight = FontWeight.Bold, style = Figures)
        Text(label, color = colors.secondary, fontSize = 12.sp)
    }
}

/** The collection at a glance: one bar split by state, then each state with its count, and what is due now. */
@Composable
internal fun CardsMixCard(stats: StudyStats, colors: StatsColors, desktop: Boolean, modifier: Modifier) {
    val young = (stats.reviewCards - stats.matureCards).coerceAtLeast(0)
    val suspended = (stats.cards - stats.newCards - stats.learningCards - stats.reviewCards).coerceAtLeast(0)
    val parts = listOf(
        Triple(CardStage.Unreviewed.label, stats.newCards, CardStage.Unreviewed.color),
        Triple(CardStage.InReview.label, stats.learningCards, CardStage.InReview.color),
        Triple(CardStage.Memorizing.label, young, CardStage.Memorizing.color),
        Triple(CardStage.Stable.label, stats.matureCards, CardStage.Stable.color),
        Triple("Suspended", suspended, colors.border),
    )
    StatsCard("Your cards", colors, modifier) {
        Text(
            "${countOf(stats.cards, "card")} · ${groupedCount(stats.matureCards)} stable (21+ days between reviews)",
            color = colors.secondary,
            fontSize = 12.sp,
        )
        Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(colors.border)) {
            parts.forEach { (_, count, color) ->
                if (count > 0) Box(Modifier.weight(count.toFloat()).fillMaxHeight().background(color))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            parts.filter { (label, count, _) -> count > 0 || label != "Suspended" }.forEach { (label, count, color) ->
                LegendLine(label, groupedCount(count), color, colors)
            }
            LegendLine("Due now", groupedCount(stats.dueCards), null, colors)
        }
    }
}

@Composable
private fun LegendLine(label: String, value: String, color: Color?, colors: StatsColors) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color ?: Color.Transparent))
        Text(label, Modifier.weight(1f).padding(start = 9.dp), color = colors.secondary, fontSize = 13.sp)
        Text(value, color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = Figures)
    }
}

/** The last 30 days: the line that sums them up, the bars, and where they start and end. */
@Composable
internal fun MonthCard(days: List<DailyStudyStats>, colors: StatsColors, modifier: Modifier) {
    StatsCard("Last 30 days", colors, modifier) {
        Text(statsMonthLine(days), color = colors.secondary, fontSize = 12.sp)
        DailyReviewChart(days, colors.accent)
        Row(Modifier.fillMaxWidth()) {
            Text(
                days.firstOrNull()?.let { formatStudyDate(it.epochDay).substringBeforeLast(',') }.orEmpty(),
                Modifier.weight(1f),
                color = colors.secondary,
                fontSize = 10.sp,
            )
            Text("Today", color = colors.secondary, fontSize = 10.sp)
        }
    }
}
