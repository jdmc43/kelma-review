package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import tech.kelma.app.words.NoteHit
import tech.kelma.app.words.StateSource
import tech.kelma.app.words.WordDetail
import tech.kelma.app.words.romanize
import tech.kelma.app.words.WordDisplay
import tech.kelma.app.words.WordNote
import tech.kelma.app.words.WordStage
import tech.kelma.app.words.lexiconLanguage
import tech.kelma.app.words.stripArabicMarks

/** What a word's detail can do. */
internal class WordDetailActions(
    val mark: (WordStage?) -> Unit,
    val setMeaning: (String) -> Unit,
    val notesToLink: suspend () -> List<NoteHit>,
    val link: (String) -> Unit,
    val unlink: (String) -> Unit,
    val makeCard: () -> Unit,
)

/** The headword (Hybrid: its romanization under it), what it is (part of speech, rank), and its meaning (editable). */
@Composable
internal fun WordHeader(detail: WordDetail, language: String, colors: WordsColors, desktop: Boolean, display: WordDisplay, onMeaning: (String) -> Unit) {
    val row = detail.row
    val english = lexiconLanguage(language)?.english ?: language
    val shown = display.show(row.headword, detail.romanizations.headword)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(shown.text, color = colors.primary, fontSize = if (desktop) 34.sp else 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("word-headword"))
        shown.roman?.let { Text(it, color = colors.secondary, fontSize = if (desktop) 20.sp else 18.sp, modifier = Modifier.testTag("word-roman")) }
        val facts = listOfNotNull(
            row.pos.ifBlank { null },
            if (row.rank > 0) "#${formatCount(row.rank)} in everyday $english" else "your own lemma",
        )
        Text(facts.joinToString(" · "), color = colors.secondary, fontSize = 14.sp)
        MeaningEditor(row.meaning, colors, onMeaning)
    }
}

@Composable
private fun MeaningEditor(meaning: String, colors: WordsColors, onSave: (String) -> Unit) {
    var editing by remember(meaning) { mutableStateOf(false) }
    var text by remember(meaning) { mutableStateOf(meaning) }
    if (!editing) {
        Text(
            meaning.ifBlank { "Add a meaning" },
            color = if (meaning.isBlank()) colors.muted else colors.primary,
            fontSize = 19.sp,
            modifier = Modifier.clickable { editing = true }.padding(vertical = 4.dp).testTag("word-meaning"),
        )
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Meaning") }, modifier = Modifier.weight(1f).testTag("word-meaning-field"))
        TextButton(onClick = { onSave(text); editing = false }) { Text("Save") }
    }
}

/** Arabic script: what the headword can also be when written without vowels (romanized as the script setting says). */
@Composable
internal fun PlainSpellingNote(detail: WordDetail, colors: WordsColors, display: WordDisplay) {
    if (detail.plainAlso.isEmpty()) return
    val others = detail.plainAlso.take(3).joinToString(", ") { hit ->
        val spelling = hit.lemmaSpelling ?: hit.lemma
        display.show(spelling, romanize(spelling, display.language)).let { if (it.roman != null) "${it.text} (${it.roman})" else it.text }
    }
    Surface(color = CardStage.InReview.color.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, CardStage.InReview.color.copy(alpha = 0.4f))) {
        Text(
            "Written without vowels, ${stripArabicMarks(detail.row.headword)} can also be $others. On a vowelled card Kelma tells them apart.",
            color = colors.primary, fontSize = 13.sp, modifier = Modifier.padding(12.dp),
        )
    }
}

/** Why the word has its state: the learner's mark, or its notes' cards (each with its stage and when it's due). */
@Composable
internal fun WordStateSection(detail: WordDetail, colors: WordsColors, desktop: Boolean, nowMillis: Long, onUnlink: (String) -> Unit) {
    val row = detail.row
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StageDot(row.stage, colors, 9.dp)
            Text(row.stage?.label ?: "Not one of your lemmas yet", color = colors.primary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            val why = when {
                row.stage == null -> ""
                row.from == StateSource.Mark -> "· marked by you"
                else -> "· from ${row.cards} card${if (row.cards == 1) "" else "s"}"
            }
            Text(why, color = colors.secondary, fontSize = 14.sp)
        }
        detail.notes.forEach { note -> WordNoteCard(note, colors, desktop, nowMillis, onUnlink) }
    }
}

@Composable
private fun WordNoteCard(note: WordNote, colors: WordsColors, desktop: Boolean, nowMillis: Long, onUnlink: (String) -> Unit) {
    val card = note.cards.filterNot { it.suspended }.maxByOrNull { it.stage?.ordinal ?: -1 } ?: note.cards.firstOrNull()
    var menu by remember { mutableStateOf(false) }
    Surface(color = colors.surface, shape = RoundedCornerShape(if (desktop) 12.dp else 14.dp), border = BorderStroke(1.dp, colors.border)) {
        Box {
            Row(Modifier.fillMaxWidth().clickable { menu = true }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("${note.front} → ${note.back}", color = colors.primary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(deckLeafName(note.deck), color = colors.secondary, fontSize = 13.sp, maxLines = 1)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val due = card?.dueAtMillis?.let { "due ${browseDayLabel(it, nowMillis)}" } ?: "new"
                    Text(if (card?.suspended == true) "suspended" else due, color = colors.secondary, fontSize = 13.sp)
                    Text(card?.stage?.label.orEmpty(), color = card?.stage.color(colors), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("This card doesn't teach this lemma") }, onClick = { menu = false; onUnlink(note.guid) })
            }
        }
    }
}

/** Mark ▾ (a stage, ignored, or clear the mark), Link a card, Make a card. */
@Composable
internal fun WordActionRow(detail: WordDetail, actions: WordDetailActions, modifier: Modifier = Modifier) {
    var markMenu by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) {
            OutlinedButton(onClick = { markMenu = true }, contentPadding = ActionPadding, modifier = Modifier.fillMaxWidth().testTag("word-mark")) { ActionText("Mark ▾") }
            DropdownMenu(expanded = markMenu, onDismissRequest = { markMenu = false }) {
                (WordStage.Stages + WordStage.Ignored).forEach { stage ->
                    DropdownMenuItem(text = { Text(stage.label) }, onClick = { markMenu = false; actions.mark(stage) })
                }
                if (detail.mark != null) {
                    DropdownMenuItem(text = { Text("Clear my mark") }, onClick = { markMenu = false; actions.mark(null) })
                }
            }
        }
        OutlinedButton(onClick = { linking = true }, contentPadding = ActionPadding, modifier = Modifier.weight(1f).testTag("word-link")) { ActionText("Link a card") }
        OutlinedButton(onClick = actions.makeCard, contentPadding = ActionPadding, modifier = Modifier.weight(1f).testTag("word-make-card")) { ActionText("Make a card") }
    }
    if (linking) LinkCardDialog(detail, actions) { linking = false }
}

private val ActionPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 10.dp)

@Composable
private fun ActionText(text: String) = Text(text, maxLines = 1, fontSize = 15.sp)

@Composable
private fun LinkCardDialog(detail: WordDetail, actions: WordDetailActions, onDismiss: () -> Unit) {
    var hits by remember { mutableStateOf<List<NoteHit>?>(null) }
    LaunchedEffect(detail.row.id) { hits = actions.notesToLink() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Which card teaches ${detail.row.headword}?") },
        text = {
            val found = hits
            when {
                found == null -> Text("Looking for cards with ${detail.row.headword} or its forms…")
                found.isEmpty() -> Text("No card has ${detail.row.headword} or one of its forms yet. Make a card for it.")
                else -> LazyColumn(Modifier.height(360.dp)) {
                    items(found, key = { it.guid }) { hit ->
                        Column(Modifier.fillMaxWidth().clickable { actions.link(hit.guid); onDismiss() }.padding(vertical = 10.dp)) {
                            Text("${hit.front} → ${hit.back}", maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(deckLeafName(hit.deck), fontSize = 13.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Every section of a word's detail, top to bottom (the phone's screen; the desktop panel uses the same parts). */
@Composable
internal fun WordDetailSections(
    detail: WordDetail,
    language: String,
    colors: WordsColors,
    desktop: Boolean,
    nowMillis: Long,
    actions: WordDetailActions,
    display: WordDisplay = WordDisplay.Plain,
) {
    Column(verticalArrangement = Arrangement.spacedBy(if (desktop) 18.dp else 20.dp)) {
        WordHeader(detail, language, colors, desktop, display, actions.setMeaning)
        PlainSpellingNote(detail, colors, display)
        WordStateSection(detail, colors, desktop, nowMillis, actions.unlink)
        WordFormsSection(detail.forms, colors, desktop, display) { form ->
            detail.romanizations.of(form) ?: detail.romanizations.headword.takeIf { form == detail.row.headword }
        }
        Spacer(Modifier.height(4.dp).width(1.dp))
    }
}
