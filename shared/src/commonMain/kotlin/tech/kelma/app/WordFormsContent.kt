package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.words.FormsGrid
import tech.kelma.app.words.FormsRow
import tech.kelma.app.words.FormsTable
import tech.kelma.app.words.ShownText
import tech.kelma.app.words.WordDisplay

/**
 * A word's forms as tables (a noun's cases, an adjective's degrees and declension, a verb's tenses), and the rest;
 * written as the language's script setting says ([display]: Hybrid, each form's romanization under it).
 */
@Composable
internal fun WordFormsSection(
    forms: FormsTable,
    colors: WordsColors,
    desktop: Boolean,
    display: WordDisplay = WordDisplay.Plain,
    romanOf: (String) -> String? = { null },
) {
    if (forms.isEmpty) return
    val show = { form: String -> display.show(form, romanOf(form)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Forms", color = colors.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        forms.grids.forEach { grid ->
            if (grid.title.isNotEmpty()) Text(grid.title, color = colors.secondary, fontSize = 13.sp)
            FormsGridBlocks(grid, colors, show)
        }
        if (forms.others.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                forms.others.take(if (desktop) 24 else 16).forEach { form ->
                    Surface(color = colors.surface, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, colors.border)) {
                        ShownWord(show(form.form), colors, 14, Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
            }
        }
    }
}

/** A cell as shown: its forms, and (Hybrid) their romanizations on a second line; an empty cell is a dash. */
private fun FormsRow.shown(index: Int, show: (String) -> ShownText): ShownText {
    val forms = cells.getOrNull(index).orEmpty().map(show)
    if (forms.isEmpty()) return ShownText("—")
    val romans = forms.mapNotNull { it.roman }
    return ShownText(forms.joinToString(" · ") { it.text }, romans.takeIf { it.isNotEmpty() }?.joinToString(" · "))
}

/**
 * A table in as many blocks as its place needs: its columns measured, the ones that don't fit continued in another
 * block below with the same row labels (a verb's fourth tense on a narrow panel), so nothing is hidden or broken.
 */
@Composable
private fun FormsGridBlocks(grid: FormsGrid, colors: WordsColors, show: (String) -> ShownText) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val room = maxWidth - GridPadding * 2 - 2.dp
        val blocks = remember(grid, room, density, show) {
            val widthOf = { texts: List<String>, size: Int ->
                val widest = texts.maxOfOrNull { measurer.measure(it, TextStyle(fontSize = size.sp)).size.width } ?: 0
                with(density) { widest.toDp() } + CellPadding * 2
            }
            val labels = if (grid.rows.any { it.label.isNotEmpty() }) widthOf(grid.rows.map { it.label }, 14) else 0.dp
            val count = grid.rows.maxOfOrNull { it.cells.size } ?: 0
            val widths = (0 until count).map { index ->
                val cells = grid.rows.map { it.shown(index, show) }
                maxOf(
                    widthOf(listOfNotNull(grid.columns.getOrNull(index)), 13),
                    widthOf(cells.map { it.text }, 15),
                    widthOf(cells.mapNotNull { it.roman }, 13),
                )
            }
            val blocks = mutableListOf<MutableList<Int>>()
            var used = labels
            for (index in 0 until count) {
                if (blocks.isEmpty() || (used + widths[index] > room && blocks.last().isNotEmpty())) {
                    blocks += mutableListOf<Int>()
                    used = labels
                }
                blocks.last() += index
                used += widths[index]
            }
            blocks.map { indices -> grid.slice(indices) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { blocks.forEach { FormsGridSurface(it, colors, show) } }
    }
}

private val GridPadding = 6.dp
private val CellPadding = 8.dp

private fun FormsGrid.slice(indices: List<Int>): FormsGrid = copy(
    columns = if (columns.isEmpty()) columns else indices.map { columns.getOrElse(it) { "" } },
    rows = rows.map { row -> row.copy(cells = indices.map { row.cells.getOrNull(it).orEmpty() }) },
)

/** One block, column by column: each as wide as its longest entry, on one line; Hybrid, two lines a cell. */
@Composable
private fun FormsGridSurface(grid: FormsGrid, colors: WordsColors, show: (String) -> ShownText) {
    val header = if (grid.columns.isNotEmpty()) "" else null
    val count = grid.rows.maxOfOrNull { it.cells.size } ?: 0
    val columns = (0 until count).map { index -> grid.rows.map { it.shown(index, show) } }
    // Every cell of a table as tall, so its rows line up across its columns.
    val height = if (columns.any { cells -> cells.any { it.roman != null } }) 56.dp else 40.dp
    Surface(color = colors.surface, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, colors.border)) {
        // As wide as the table (its dividers end with it); sideways only if one column is wider than the place.
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = GridPadding)) {
            if (grid.rows.any { it.label.isNotEmpty() }) {
                FormsColumn(header, grid.rows.map { ShownText(it.label) }, colors, colors.secondary, 14, height)
            }
            columns.forEachIndexed { index, cells ->
                FormsColumn(grid.columns.getOrNull(index) ?: header, cells, colors, colors.primary, 15, height)
            }
        }
    }
}

@Composable
private fun FormsColumn(header: String?, cells: List<ShownText>, colors: WordsColors, color: Color, size: Int, height: Dp) {
    Column(Modifier.width(IntrinsicSize.Max)) {
        if (header != null) FormsCell(ShownText(header), colors, colors.secondary, 13, divider = false, 40.dp)
        cells.forEachIndexed { index, text -> FormsCell(text, colors, color, size, divider = header != null || index > 0, height) }
    }
}

@Composable
private fun FormsCell(text: ShownText, colors: WordsColors, color: Color, size: Int, divider: Boolean, height: Dp) {
    Column(Modifier.fillMaxWidth()) {
        if (divider) HorizontalDivider(color = colors.border)
        Column(Modifier.height(height).padding(horizontal = CellPadding), verticalArrangement = Arrangement.Center) {
            Text(text.text, color = color, fontSize = size.sp, maxLines = 1, softWrap = false)
            text.roman?.let { Text(it, color = colors.muted, fontSize = 13.sp, maxLines = 1, softWrap = false) }
        }
    }
}
