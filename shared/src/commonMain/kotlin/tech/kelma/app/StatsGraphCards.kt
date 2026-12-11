package tech.kelma.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Every graph section, in the order shown under the heatmap; on a wide screen in two columns (each card keeps its
 * own height, so the columns read top to bottom).
 */
@Composable
internal fun StudyGraphCards(graphs: StudyGraphs, colors: StatsColors, columns: Int = 1) {
    val cards: List<@Composable () -> Unit> = listOf(
        { FutureDueCard(graphs.futureDue, colors) },
        { TrueRetentionCard(graphs.retention, colors) },
        { AnswerButtonsCard(graphs.answerButtons, colors) },
        { HoursCard(graphs.hours, colors) },
        { IntervalsCard(graphs.intervals, colors) },
    )
    if (columns <= 1) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { cards.forEach { it() } }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        (0 until columns).forEach { column ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                cards.filterIndexed { index, _ -> index % columns == column }.forEach { it() }
            }
        }
    }
}

@Composable
private fun FutureDueCard(futureDue: List<Int>, colors: StatsColors) = StatsCard("Future due", colors) {
    val tomorrow = futureDue.getOrElse(1) { 0 }
    Text(
        "Due today ${futureDue.firstOrNull() ?: 0} · tomorrow $tomorrow · next 30 days ${futureDue.sum()}",
        color = colors.secondary,
        fontSize = 12.sp,
    )
    BarChart(futureDue, colors.accent, colors, "stats-future-due", "Cards due over the next 30 days")
    AxisLabels(listOf(0 to "Today", 10 to "+10d", 20 to "+20d", 29 to "+29d"), futureDue.size, colors)
}

@Composable
private fun TrueRetentionCard(rows: List<RetentionRow>, colors: StatsColors) = StatsCard("True retention", colors) {
    Text(
        "How often reviews of cards in review were passed (not Again). Stable cards had an interval of 21 days or more.",
        color = colors.secondary,
        fontSize = 12.sp,
    )
    RetentionHeader(colors)
    rows.forEach { row ->
        RetentionLine(
            row.label,
            listOf(row.youngPassed to row.youngTotal, row.maturePassed to row.matureTotal, row.totalPassed to row.total),
            colors,
        )
    }
}

@Composable
private fun RetentionHeader(colors: StatsColors) {
    Row(Modifier.fillMaxWidth()) {
        Spacer(Modifier.weight(1.3f))
        listOf(CardStage.Memorizing.label, CardStage.Stable.label, "Total").forEach {
            Text(it, Modifier.weight(1f), color = colors.secondary, fontSize = 11.sp, textAlign = TextAlign.End)
        }
    }
}

/** Each cell: the pass rate, with the number of reviews below it (so long numbers never run together). */
@Composable
private fun RetentionLine(label: String, cells: List<Pair<Int, Int>>, colors: StatsColors) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1.3f), color = colors.secondary, fontSize = 13.sp)
        cells.forEach { (passed, total) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(
                    if (total == 0) "—" else "${passed * 100 / total}%",
                    color = colors.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (total > 0) Text(groupedCount(total), color = colors.secondary, fontSize = 10.sp)
            }
        }
    }
}

/** 25696 → "25,696". */
internal fun groupedCount(value: Int): String = value.toString().reversed().chunked(3).joinToString(",").reversed()

@Composable
private fun AnswerButtonsCard(rows: List<AnswerButtonRow>, colors: StatsColors) = StatsCard("Answer buttons", colors) {
    Text("Last year · Again, Hard, Good, Easy", color = colors.secondary, fontSize = 12.sp)
    val buttonColors = listOf(KelmaColors.Bad, KelmaColors.Hard, KelmaColors.Good, KelmaColors.Easy)
    rows.forEach { row ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(
                    cardStageLabel(row.label),
                    Modifier.weight(1f),
                    color = colors.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    row.correctRate?.let { "${(it * 100).toInt()}% correct · ${groupedCount(row.total)}" } ?: "No reviews",
                    color = colors.secondary,
                    fontSize = 12.sp,
                )
            }
            Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(colors.border)) {
                row.counts.forEachIndexed { index, count ->
                    if (count > 0) Box(Modifier.weight(count.toFloat()).fillMaxHeight().background(buttonColors[index]))
                }
            }
        }
    }
}

@Composable
private fun HoursCard(hours: List<HourStats>, colors: StatsColors) = StatsCard("Reviews by hour", colors) {
    val busiest = hours.maxByOrNull(HourStats::reviews)?.takeIf { it.reviews > 0 }
    val best = hours.filter { it.reviews >= 10 }.maxByOrNull { it.correct.toDouble() / it.reviews }
    Text(
        listOfNotNull(
            "Last 30 days",
            busiest?.let { "most at ${hourLabel(it.hour)}" },
            best?.let { "best recall at ${hourLabel(it.hour)} (${it.correct * 100 / it.reviews}%)" },
        ).joinToString(" · "),
        color = colors.secondary,
        fontSize = 12.sp,
    )
    BarChart(hours.map(HourStats::reviews), colors.accent, colors, "stats-hours", "Reviews by hour of day")
    AxisLabels(listOf(0, 6, 12, 18, 23).map { it to hourLabel(it) }, hours.size, colors)
}

private fun hourLabel(hour: Int): String = when {
    hour == 0 -> "12 AM"
    hour < 12 -> "$hour AM"
    hour == 12 -> "12 PM"
    else -> "${hour - 12} PM"
}

@Composable
private fun IntervalsCard(buckets: List<IntervalBucket>, colors: StatsColors) = StatsCard("Card intervals", colors) {
    val maximum = buckets.maxOfOrNull(IntervalBucket::count)?.coerceAtLeast(1) ?: 1
    Text("How long until each card in review is shown again", color = colors.secondary, fontSize = 12.sp)
    buckets.forEach { bucket ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(bucket.label, Modifier.width(92.dp), color = colors.secondary, fontSize = 12.sp)
            Box(Modifier.weight(1f).height(14.dp)) {
                if (bucket.count > 0) {
                    Box(
                        Modifier.fillMaxWidth(bucket.count.toFloat() / maximum).fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp)).background(colors.accent),
                    )
                }
            }
            Text(bucket.count.toString(), Modifier.width(48.dp), color = colors.primary, fontSize = 12.sp, textAlign = TextAlign.End)
        }
    }
}

@Composable
private fun BarChart(values: List<Int>, color: Color, colors: StatsColors, tag: String, description: String) {
    val maximum = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    Canvas(
        Modifier.fillMaxWidth().height(110.dp).testTag(tag).semantics { contentDescription = description },
    ) {
        val slot = size.width / values.size.coerceAtLeast(1)
        drawLine(colors.border, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
        values.forEachIndexed { index, value ->
            if (value <= 0) return@forEachIndexed
            val height = (size.height - 2f) * value / maximum
            drawRoundRect(
                color = color,
                topLeft = Offset(slot * index + slot * 0.15f, size.height - height),
                size = Size(slot * 0.7f, height),
                cornerRadius = CornerRadius(slot * 0.15f),
            )
        }
    }
}

/** Labels centered under the bars they name (bar index to text), kept inside the chart's width. */
@Composable
private fun AxisLabels(labels: List<Pair<Int, String>>, bars: Int, colors: StatsColors) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(color = colors.secondary, fontSize = 10.sp)
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val slot = size.width / bars.coerceAtLeast(1)
        labels.forEach { (bar, text) ->
            val layout = measurer.measure(text, style)
            val x = (slot * (bar + 0.5f) - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
            drawText(layout, topLeft = Offset(x, 0f))
        }
    }
}
