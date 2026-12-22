package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.words.WordFilter
import tech.kelma.app.words.ShownText
import tech.kelma.app.words.WordRow
import tech.kelma.app.words.WordSort
import tech.kelma.app.words.WordStage
import tech.kelma.app.words.lemmaRow

/** Desktop: languages and filters on the left, the words in the middle, the chosen word on the right. */
@Composable
internal fun WordsDesktop(view: WordsView, navigation: WordsNavigation) {
    val colors = WordsColors.of(desktop = true)
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.safeContentPadding()) {
            DesktopTopToolbar(navigation.onDecks, navigation.onSync, navigation.onAdd, navigation.onBrowse, navigation.onOptions, navigation.syncing, "Lemmas")
            HorizontalDivider(color = colors.border)
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // The word's panel grows with the window (a whole verb's or adjective's table fits on a wide one).
                val detailWidth = (maxWidth * 0.34f).coerceIn(380.dp, 480.dp)
                Row(Modifier.fillMaxSize()) {
                    WordsSidebar(view, colors)
                    VerticalDivider(color = colors.border)
                    Box(Modifier.weight(1f).fillMaxHeight()) { WordsCenter(view, colors) }
                    VerticalDivider(color = colors.border)
                    WordDetailPanel(view, colors, detailWidth)
                }
            }
        }
    }
}

@Composable
private fun WordsSidebar(view: WordsView, colors: WordsColors) {
    var adding by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    // With no language yet, choosing one is all there is to do here.
    val none = view.state.languagesRead && view.state.languages.isEmpty()
    LaunchedEffect(none) { if (none) adding = true }
    val overview = view.state.overview
    Column(Modifier.width(220.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SidebarHeading("Languages", colors)
        view.state.languages.forEach { language ->
            SidebarItem(language.name, formatCount(language.words), language.code == view.state.language, colors, Modifier.testTag("words-language-${language.code}")) {
                view.onLanguage(language.code)
            }
        }
        TextButton(onClick = { adding = true }) { Text("+ Add a language", color = colors.secondary) }
        if (view.state.net != null) {
            TextButton(onClick = { linking = true }, modifier = Modifier.testTag("words-link-cards")) { Text("Link my cards…", color = colors.secondary) }
        }
        if (overview != null) {
            Spacer(Modifier.height(12.dp))
            SidebarHeading("Lemmas", colors)
            WordFilter.entries.forEach { filter ->
                val stage = when (filter) {
                    WordFilter.Stable -> WordStage.Stable
                    WordFilter.Memorizing -> WordStage.Memorizing
                    WordFilter.InReview -> WordStage.InReview
                    WordFilter.Unreviewed -> WordStage.Unreviewed
                    WordFilter.Ignored -> WordStage.Ignored
                    else -> null
                }
                SidebarItem(filter.label, formatCount(overview.count(filter)), filter == view.filter, colors, leading = stage?.let { { StageDot(it, colors) } }) {
                    view.onFilter(filter)
                }
            }
        }
    }
    if (adding) AddWordLanguageDialog(view.state.languages.map { it.code }.toSet(), { adding = false }) { code -> adding = false; view.onAddLanguage(code) }
    if (linking) LinkDeckCardsDialog(view.decks(), view.linkDeck) { linking = false }
}

@Composable
private fun SidebarHeading(text: String, colors: WordsColors) =
    Text(text, color = colors.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp))

@Composable
private fun SidebarItem(
    label: String,
    count: String,
    selected: Boolean,
    colors: WordsColors,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().background(if (selected) colors.raised else colors.background, kelmaRounded(10.dp)).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        leading?.invoke()
        Text(label, color = colors.primary, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1)
        Text(count, color = colors.muted, fontSize = 13.sp)
    }
}

@Composable
private fun WordsCenter(view: WordsView, colors: WordsColors) {
    val state = view.state
    val overview = state.overview
    when {
        state.languages.isEmpty() && !state.loading -> WordsMessage(
            "No lemmas yet",
            "Add the language you're learning: Kelma links your cards to its lemmas and shows how much of it you know.",
            colors,
        )
        state.error != null -> WordsMessage("The lemmas couldn't load", state.error, colors, "Try again" to view.onRetry)
        overview == null -> WordsMessage("Reading your lemmas…", "The first time, Kelma downloads the language's lemma list (1–15 MB).", colors, busy = true)
        else -> Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(formatCount(overview.count(WordFilter.All)), color = colors.primary, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text(if (overview.count(WordFilter.All) == 1) "  lemma" else "  lemmas", color = colors.secondary, fontSize = 18.sp, modifier = Modifier.padding(bottom = 5.dp))
                Spacer(Modifier.weight(1f))
                WordStageLegend(overview, colors, 14)
            }
            WordStageBar(overview, colors, 6.dp)
            overview.coverage?.let { WordCoverageCard(it, overview.language, colors, desktop = true) }
            LearningPathPanel(overview.language, colors)
            SearchAndSort(view, colors)
            WordsTable(view, colors, Modifier.weight(1f))
            NextToLearn(view, colors)
        }
    }
}

@Composable
private fun SearchAndSort(view: WordsView, colors: WordsColors) {
    var sortMenu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            view.query, view.onQuery, singleLine = true, placeholder = { Text("Search a lemma or any of its forms", maxLines = 1) },
            modifier = Modifier.weight(1f).testTag("words-search"),
        )
        WordScriptMenu(view, colors, 15)
        Box {
            TextButton(onClick = { sortMenu = true }) { Text("${view.sort.label} ▾", color = colors.primary) }
            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                WordSort.entries.forEach { sort -> DropdownMenuItem(text = { Text(sort.label) }, onClick = { sortMenu = false; view.onSort(sort) }) }
            }
        }
    }
}

@Composable
private fun WordsTable(view: WordsView, colors: WordsColors, modifier: Modifier) {
    Column(modifier) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text("Lemma", color = colors.secondary, fontSize = 14.sp, modifier = Modifier.weight(1.2f))
            Text("Meaning", color = colors.secondary, fontSize = 14.sp, modifier = Modifier.weight(1.4f))
            Text("Cards", color = colors.secondary, fontSize = 14.sp, modifier = Modifier.width(56.dp))
            Text("Common", color = colors.secondary, fontSize = 14.sp, modifier = Modifier.width(72.dp))
        }
        HorizontalDivider(color = colors.border)
        if (view.rows.isEmpty()) {
            Text(if (view.query.isBlank()) "No lemmas here yet." else "None of your lemmas matches.", color = colors.muted, modifier = Modifier.padding(16.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(view.rows, key = { it.id }) { row ->
                WordTableRow(row, view.display.headword(row.id, row.headword), row.id == view.detail?.row?.id, colors) { view.onSelect(row) }
            }
        }
    }
}

@Composable
private fun WordTableRow(row: WordRow, shown: ShownText, selected: Boolean, colors: WordsColors, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().background(if (selected) colors.raised else colors.background).clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 12.dp).testTag("words-row"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1.2f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StageDot(row.stage, colors)
                ShownWord(shown, colors, 16)
            }
            Text(
                if (row.stage == WordStage.Ignored) "ignored" else row.meaning, color = if (row.stage == WordStage.Ignored) colors.muted else colors.secondary,
                fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.4f),
            )
            Text(if (row.cards == 0) "—" else row.cards.toString(), color = colors.secondary, fontSize = 15.sp, modifier = Modifier.width(56.dp))
            Text(if (row.rank == 0) "—" else "#${formatCount(row.rank)}", color = colors.secondary, fontSize = 15.sp, modifier = Modifier.width(72.dp))
        }
        HorizontalDivider(color = colors.border)
    }
}

@Composable
private fun NextToLearn(view: WordsView, colors: WordsColors) {
    val next = view.state.overview?.nextToLearn.orEmpty()
    if (next.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Next to learn", color = colors.primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        next.take(8).forEach { entry ->
            Surface(
                color = colors.background, shape = kelmaRounded(18.dp), border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.clickable { view.onSelect(lemmaRow(entry)) },
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShownWord(view.display.headword(entry.id, entry.spelling), colors, 14)
                    Text("#${formatCount(entry.rank)}", color = colors.muted, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun WordDetailPanel(view: WordsView, colors: WordsColors, width: Dp) {
    val detail = view.detail
    val actions = view.actions
    Column(Modifier.width(width).fillMaxHeight().padding(24.dp)) {
        if (detail == null || actions == null) {
            Text("Choose a lemma to see its forms, its cards and why it has its state.", color = colors.muted, fontSize = 14.sp)
            return@Column
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            WordDetailSections(detail, view.state.language.orEmpty(), colors, desktop = true, view.nowMillis, actions, view.display)
        }
        Spacer(Modifier.height(12.dp))
        WordActionRow(detail, actions, Modifier.fillMaxWidth())
    }
}
