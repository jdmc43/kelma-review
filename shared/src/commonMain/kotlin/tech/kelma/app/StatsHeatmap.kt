package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber

/** A streak calendar: one square per study day, columns are weeks, darker squares had more reviews. */
@Composable
internal fun StudyHeatmapCard(graphs: StudyGraphs, bestStreak: Int, desktop: Boolean, colors: StatsColors) {
    val shownDays = if (desktop) 53 * 7 else 26 * 7
    val days = remember(graphs.heatmap, shownDays) { graphs.heatmap.takeLast(shownDays) }
    // Rows are weekdays (Monday at the top), so the first column may start part-way down.
    val lead = remember(days) { days.firstOrNull()?.let { heatmapLead(it.epochDay) } ?: 0 }
    // Before stats load there are no days yet: keep the full width of empty weeks.
    val weeks = if (days.isEmpty()) shownDays / 7 else (lead + days.size + 6) / 7
    val levels = remember(days) { heatmapLevels(days.map(DailyStudyStats::reviews)) }
    var selected by remember(days) { mutableStateOf<DailyStudyStats?>(null) }
    StatsCard("Your year", colors) {
        Text(
            // The best streak once there is one: "best streak 0 days" says nothing.
            "${countOf(graphs.daysStudiedLastYear, "day")} studied in the last year" +
                if (bestStreak > 0) " · best streak ${countOf(bestStreak, "day")}" else "",
            color = colors.secondary,
            fontSize = 12.sp,
        )
        val summary = "Review heatmap of the last $weeks weeks. ${graphs.daysStudiedLastYear} days studied in the last year."
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(weeks / 7f).testTag("stats-heatmap")
                .semantics { contentDescription = summary }
                .pointerInput(days) {
                    detectTapGestures { tap ->
                        val cell = size.width / weeks.toFloat()
                        val index = (tap.x / cell).toInt() * 7 + (tap.y / cell).toInt() - lead
                        selected = days.getOrNull(index)
                    }
                },
        ) {
            val cell = size.width / weeks
            val gap = (cell * 0.16f).coerceAtLeast(1f)
            days.forEachIndexed { index, day ->
                val position = index + lead
                drawRoundRect(
                    color = heatmapColor(levels[index], colors),
                    topLeft = Offset((position / 7) * cell + gap / 2, (position % 7) * cell + gap / 2),
                    size = Size(cell - gap, cell - gap),
                    cornerRadius = CornerRadius(cell * 0.18f),
                )
                if (day == selected) {
                    drawRoundRect(
                        color = colors.primary,
                        topLeft = Offset((position / 7) * cell, (position % 7) * cell),
                        size = Size(cell, cell),
                        cornerRadius = CornerRadius(cell * 0.22f),
                        style = Stroke(width = gap.coerceAtLeast(1.5f)),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                selected?.let {
                    "${formatStudyDate(it.epochDay)} · ${countOf(it.reviews, "review")} · " +
                        formatStudyDuration(it.studiedMillis)
                }
                    ?: "Choose a day to see its reviews",
                Modifier.weight(1f),
                color = colors.secondary,
                fontSize = 12.sp,
            )
            Text("Less", color = colors.secondary, fontSize = 10.sp)
            (0..4).forEach { level ->
                Surface(Modifier.size(10.dp), shape = RoundedCornerShape(2.dp), color = heatmapColor(level, colors)) {}
            }
            Text("More", color = colors.secondary, fontSize = 10.sp)
        }
    }
}

/** Empty cells before the first day so that rows are weekdays, Monday first. */
internal fun heatmapLead(epochDay: Long): Int = LocalDate.fromEpochDays(epochDay.toInt()).dayOfWeek.isoDayNumber - 1

/** 0 for no reviews; 1–4 by the quarter of the busier days the day falls in. */
internal fun heatmapLevels(counts: List<Int>): List<Int> {
    val active = counts.filter { it > 0 }.sorted()
    if (active.isEmpty()) return counts.map { 0 }
    fun quartile(fraction: Double) = active[((active.size - 1) * fraction).toInt()]
    val thresholds = listOf(quartile(0.25), quartile(0.5), quartile(0.75))
    return counts.map { count ->
        when {
            count <= 0 -> 0
            count <= thresholds[0] -> 1
            count <= thresholds[1] -> 2
            count <= thresholds[2] -> 3
            else -> 4
        }
    }
}

private fun heatmapColor(level: Int, colors: StatsColors): Color = when (level) {
    0 -> colors.border
    else -> lerp(colors.surface, colors.accent, 0.2f + 0.2f * level)
}

private val MonthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

internal fun formatStudyDate(epochDay: Long): String {
    val date = LocalDate.fromEpochDays(epochDay.toInt())
    return "${MonthNames[date.month.ordinal]} ${date.day}, ${date.year}"
}

/** Colors for the stats screen, chosen per platform family by the caller. */
internal data class StatsColors(
    val primary: Color,
    val secondary: Color,
    val surface: Color,
    val border: Color,
    val accent: Color,
)

@Composable
internal fun StatsCard(
    title: String,
    colors: StatsColors,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier.fillMaxWidth(),
        color = colors.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = colors.primary, fontWeight = FontWeight.Bold)
            content()
        }
    }
}
