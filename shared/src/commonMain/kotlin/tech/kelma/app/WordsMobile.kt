package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.words.WordFilter
import tech.kelma.app.words.WordRow
import tech.kelma.app.words.ShownText
import tech.kelma.app.words.WordSort
import tech.kelma.app.words.lemmaRow

/** Phones: the words as a list (the language chosen in the top bar); a word opens full screen. */
@Composable
internal fun WordsMobile(view: WordsView, navigation: WordsNavigation) {
    val colors = WordsColors.of(desktop = false)
    val detail = view.detail
    val actions = view.actions
    SystemBackHandler(enabled = detail != null) { view.onSelect(null) }
    if (detail != null && actions != null) {
        Scaffold(
            containerColor = colors.background,
            topBar = { MobileTopBar("Lemmas", onBack = { view.onSelect(null) }, backDescription = "Back to lemmas") },
            bottomBar = {
                Surface(color = colors.background) {
                    WordActionRow(detail, actions, Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp))
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
                WordDetailSections(detail, view.state.language.orEmpty(), colors, desktop = false, view.nowMillis, actions, view.display)
            }
        }
        return
    }
    Scaffold(
        containerColor = colors.background,
        topBar = { MobileTopBar("Lemmas") { LanguageMenu(view, colors) } },
        bottomBar = { MobileBottomNavigation(null, navigation.onDecks, navigation.onBrowse, navigation.onAdd, navigation.onOptions, navigation.onSync) },
    ) { padding -> WordsList(view, colors, padding) }
}

@Composable
private fun LanguageMenu(view: WordsView, colors: WordsColors) {
    var open by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    // With no language yet, choosing one is all there is to do here.
    val none = view.state.languagesRead && view.state.languages.isEmpty()
    LaunchedEffect(none) { if (none) adding = true }
    val current = view.state.languages.firstOrNull { it.code == view.state.language }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("words-language")) {
            Text("${current?.name ?: "Language"} ▾", color = colors.primary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            view.state.languages.forEach { language ->
                DropdownMenuItem(text = { Text("${language.name}  ${formatCount(language.words)}") }, onClick = { open = false; view.onLanguage(language.code) })
            }
            DropdownMenuItem(text = { Text("Add a language…") }, onClick = { open = false; adding = true })
            if (view.state.net != null) DropdownMenuItem(text = { Text("Link my cards…") }, onClick = { open = false; linking = true })
        }
    }
    if (adding) AddWordLanguageDialog(view.state.languages.map { it.code }.toSet(), { adding = false }) { code -> adding = false; view.onAddLanguage(code) }
    if (linking) LinkDeckCardsDialog(view.decks(), view.linkDeck) { linking = false }
}

@Composable
private fun WordsList(view: WordsView, colors: WordsColors, padding: PaddingValues) {
    val state = view.state
    val overview = state.overview
    when {
        state.languages.isEmpty() && !state.loading -> Box(Modifier.padding(padding)) {
            WordsMessage("No lemmas yet", "Add the language you're learning with the button above.", colors)
        }
        state.error != null -> Box(Modifier.padding(padding)) { WordsMessage("The lemmas couldn't load", state.error, colors, "Try again" to view.onRetry) }
        overview == null -> Box(Modifier.padding(padding)) {
            WordsMessage("Reading your lemmas…", "The first time, Kelma downloads the language's lemma list (1–15 MB).", colors, busy = true)
        }
        else -> LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)) {
            item(key = "summary") { WordsSummary(view, colors) }
            item(key = "path") { LearningPathPanel(overview.language, colors, Modifier.padding(top = 12.dp)) }
            item(key = "search") {
                OutlinedTextField(
                    view.query, view.onQuery, singleLine = true, placeholder = { Text("Search a lemma or any form") },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("words-search"),
                )
            }
            item(key = "filters") { FilterChips(view, colors) }
            item(key = "sort") { SortLine(view, colors) }
            items(view.rows, key = { it.id }) { row -> MobileWordRow(row, view.display.headword(row.id, row.headword), colors) { view.onSelect(row) } }
            item(key = "next") { MobileNextToLearn(view, colors) }
        }
    }
}

@Composable
private fun WordsSummary(view: WordsView, colors: WordsColors) {
    val overview = view.state.overview ?: return
    Surface(color = colors.surface, shape = kelmaRounded(18.dp), border = BorderStroke(1.dp, colors.border)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(formatCount(overview.count(WordFilter.All)), color = colors.primary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(if (overview.count(WordFilter.All) == 1) "  lemma" else "  lemmas", color = colors.secondary, fontSize = 15.sp, modifier = Modifier.padding(bottom = 3.dp))
            }
            WordStageBar(overview, colors, 6.dp)
            WordStageLegend(overview, colors, 12)
            overview.coverage?.let {
                HorizontalDivider(color = colors.border)
                WordCoverageCard(it, overview.language, colors, desktop = false)
            }
        }
    }
}

@Composable
private fun FilterChips(view: WordsView, colors: WordsColors) {
    val overview = view.state.overview ?: return
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(WordFilter.entries.filter { overview.count(it) > 0 || it == WordFilter.All }, key = { it.name }) { filter ->
            val selected = filter == view.filter
            Surface(
                color = if (selected) colors.primary else colors.surface,
                shape = kelmaRounded(18.dp),
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.clickable { view.onFilter(filter) },
            ) {
                Text(
                    if (filter == WordFilter.All) "All" else filter.label, color = if (selected) colors.background else colors.primary,
                    fontSize = 14.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun SortLine(view: WordsView, colors: WordsColors) {
    var open by remember { mutableStateOf(false) }
    // The sort, and (a language written in another script) how its words are written.
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(vertical = 6.dp).weight(1f)) {
            Text(view.sort.label, color = colors.secondary, fontSize = 13.sp, modifier = Modifier.clickable { open = true }.padding(vertical = 6.dp))
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                WordSort.entries.forEach { sort -> DropdownMenuItem(text = { Text(sort.label) }, onClick = { open = false; view.onSort(sort) }) }
            }
        }
        WordScriptMenu(view, colors, 13)
    }
}

@Composable
private fun MobileWordRow(row: WordRow, shown: ShownText, colors: WordsColors, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("words-row")) {
        Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 7.dp, end = 14.dp)) { StageDot(row.stage, colors) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                ShownWord(shown, colors, 18)
                if (row.meaning.isNotBlank()) Text(row.meaning, color = colors.secondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(row.stage?.label.orEmpty(), color = row.stage.color(colors), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (row.rank > 0) Text("#${formatCount(row.rank)}", color = colors.muted, fontSize = 13.sp)
            }
        }
        HorizontalDivider(color = colors.border)
    }
}

@Composable
private fun MobileNextToLearn(view: WordsView, colors: WordsColors) {
    val next = view.state.overview?.nextToLearn.orEmpty()
    if (next.isEmpty()) return
    Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Next to learn", color = colors.primary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("The most common lemmas you don't have yet.", color = colors.secondary, fontSize = 13.sp)
        next.forEach { entry ->
            Row(Modifier.fillMaxWidth().clickable { view.onSelect(lemmaRow(entry)) }.padding(vertical = 8.dp)) {
                ShownWord(view.display.headword(entry.id, entry.spelling), colors, 16, Modifier.weight(1f))
                Text("#${formatCount(entry.rank)}", color = colors.muted, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
