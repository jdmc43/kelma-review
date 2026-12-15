package tech.kelma.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import tech.kelma.app.words.DeckLinkReport
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.words.LexiconLanguages
import tech.kelma.app.words.WordCoverage
import tech.kelma.app.words.WordStage
import tech.kelma.app.words.WordsOverview
import tech.kelma.app.words.lexiconLanguage

/** The Words view's colours in each platform family (semantic tokens of the active scheme). */
internal data class WordsColors(
    val background: Color,
    val surface: Color,
    val raised: Color,
    val border: Color,
    val primary: Color,
    val secondary: Color,
    val muted: Color,
    val accent: Color,
) {
    companion object {
        fun of(desktop: Boolean) = if (desktop) {
            WordsColors(
                KelmaDesktopColors.Background, KelmaDesktopColors.Surface, KelmaDesktopColors.SurfaceHigh, KelmaDesktopColors.Border,
                KelmaDesktopColors.TextPrimary, KelmaDesktopColors.TextSecondary, KelmaDesktopColors.TextMuted, KelmaDesktopColors.Accent,
            )
        } else {
            WordsColors(
                KelmaColors.Background, KelmaColors.Surface, KelmaColors.SurfaceElevated, KelmaColors.SurfaceBorder,
                KelmaColors.TextPrimary, KelmaColors.TextSecondary, KelmaColors.TextMuted, KelmaColors.Good,
            )
        }
    }
}

/** A word's stage in the card stages' colours (kelma.tech's subtitle colours); ignored is muted. */
internal fun WordStage?.color(colors: WordsColors): Color = when (this) {
    WordStage.Unreviewed -> CardStage.Unreviewed.color
    WordStage.InReview -> CardStage.InReview.color
    WordStage.Memorizing -> CardStage.Memorizing.color
    WordStage.Stable -> CardStage.Stable.color
    WordStage.Ignored, null -> colors.muted
}

internal val WordStage.label: String
    get() = when (this) {
        WordStage.Unreviewed -> CardStage.Unreviewed.label
        WordStage.InReview -> CardStage.InReview.label
        WordStage.Memorizing -> CardStage.Memorizing.label
        WordStage.Stable -> CardStage.Stable.label
        WordStage.Ignored -> "Ignored"
    }

@Composable
internal fun StageDot(stage: WordStage?, colors: WordsColors, size: Dp = 8.dp) {
    val color = stage.color(colors)
    if (stage == WordStage.Ignored || stage == null) {
        Box(Modifier.size(size).clip(CircleShape).background(colors.border).padding(1.5.dp).clip(CircleShape).background(colors.surface))
    } else {
        Box(Modifier.size(size).clip(CircleShape).background(color))
    }
}

/** The learner's words by stage as one bar (the deck list's colours), stable first. */
@Composable
internal fun WordStageBar(overview: WordsOverview, colors: WordsColors, height: Dp, modifier: Modifier = Modifier) {
    val stages = listOf(WordStage.Stable, WordStage.Memorizing, WordStage.InReview, WordStage.Unreviewed)
    val counts = stages.associateWith { overview.stageCount(it) }
    val total = counts.values.sum()
    Row(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2)).background(colors.border), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        if (total > 0) {
            stages.forEach { stage ->
                val count = counts.getValue(stage)
                if (count > 0) Box(Modifier.weight(count.toFloat()).fillMaxHeight().background(stage.color(colors)))
            }
        }
    }
}

/** "312 Stable · 540 Memorizing · …" with the stage dots. */
@Composable
internal fun WordStageLegend(overview: WordsOverview, colors: WordsColors, fontSize: Int) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(WordStage.Stable, WordStage.Memorizing, WordStage.InReview, WordStage.Unreviewed).forEach { stage ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StageDot(stage, colors)
                Text("${formatCount(overview.stageCount(stage))} ${stage.label}", color = colors.secondary, fontSize = fontSize.sp)
            }
        }
    }
}

internal fun formatCount(value: Int): String = value.toString().reversed().chunked(3).joinToString(",").reversed()

/** "You know 89% of the words in everyday German speech", with how many common words make it one percent more. */
@Composable
internal fun WordCoverageCard(coverage: WordCoverage, language: String, colors: WordsColors, desktop: Boolean) {
    val english = lexiconLanguage(language)?.english ?: language
    // Desktop: a card of its own; phones: a row of the summary card.
    Surface(color = if (desktop) colors.surface else colors.surface.copy(alpha = 0f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(if (desktop) 18.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverageRing(coverage.percent, colors, if (desktop) 44.dp else 38.dp)
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    "You know ${coverage.label} of the words in everyday $english speech.",
                    color = colors.primary, fontWeight = FontWeight.Bold, fontSize = if (desktop) 15.sp else 14.sp,
                )
                val more = if (coverage.wordsToNext == 0) "" else
                    "${formatCount(coverage.wordsToNext)} more common lemma${if (coverage.wordsToNext == 1) "" else "s"} and it's ${coverage.nextPercent}%. "
                Text(more + "Counted from the words said in $english films and series.", color = colors.secondary, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun CoverageRing(percent: Int, colors: WordsColors, size: Dp) {
    Box(
        Modifier.size(size).semantics { contentDescription = "$percent percent" },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            progress = { percent / 100f },
            modifier = Modifier.size(size),
            color = CardStage.Stable.color,
            trackColor = colors.border,
            strokeWidth = 4.dp,
        )
    }
}

/** Choosing a language to add: those with a word list the learner doesn't have yet. */
@Composable
internal fun AddWordLanguageDialog(have: Set<String>, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a language") },
        text = {
            LazyColumn(Modifier.height(360.dp)) {
                items(LexiconLanguages.filter { it.code !in have }, key = { it.code }) { language ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onAdd(language.code) }.padding(vertical = 12.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(language.name, fontWeight = FontWeight.Medium)
                        if (language.english != language.name) Text(language.english)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** An empty view: no languages yet, a word list that couldn't load, or one being read. */
@Composable
internal fun WordsMessage(title: String, detail: String, colors: WordsColors, action: Pair<String, () -> Unit>? = null, busy: Boolean = false) {
    Box(Modifier.fillMaxWidth().padding(vertical = 64.dp, horizontal = 24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = colors.accent, strokeWidth = 3.dp)
            Text(title, color = colors.primary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = colors.secondary, fontSize = 14.sp)
            action?.let { (label, onClick) -> TextButton(onClick = onClick) { Text(label) } }
        }
    }
}

/** Link my cards: a deck (or every deck), then its cards linked to the words they teach, and what that did. */
@Composable
internal fun LinkDeckCardsDialog(decks: List<String>, link: suspend (String?) -> DeckLinkReport?, onDismiss: () -> Unit) {
    var deck by remember { mutableStateOf<String?>(decks.firstOrNull()) }
    var report by remember { mutableStateOf<DeckLinkReport?>(null) }
    var working by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text("Link my cards to their lemmas") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Each card whose word the lemma list places with confidence is linked to that lemma, so the lemma takes the card's stage. Cards already linked stay as they are.")
                LazyColumn(Modifier.height(220.dp)) {
                    items(listOf<String?>(null) + decks, key = { it ?: "" }) { name ->
                        Row(Modifier.fillMaxWidth().clickable { deck = name }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(selected = deck == name, onClick = { deck = name })
                            Text(name?.let(::deckTrail) ?: "Every deck")
                        }
                    }
                }
                failed?.let { Text("The cards couldn't be linked ($it). Try again.", color = MaterialTheme.colorScheme.error) }
                report?.let {
                    Text(
                        (if (it.linked == 1) "Linked 1 card to its lemma · " else "Linked ${formatCount(it.linked)} cards to their lemmas · ") +
                            "${formatCount(it.alreadyLinked)} already linked · ${formatCount(it.notPlaced)} the lemma list couldn't place.",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !working, onClick = {
                working = true
                failed = null
                scope.launch {
                    try {
                        report = link(deck)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        failed = failure.message ?: "database error"
                    } finally {
                        working = false
                    }
                }
            }) { Text(if (working) "Linking…" else "Link") }
        },
        dismissButton = { TextButton(enabled = !working, onClick = onDismiss) { Text(if (report == null) "Cancel" else "Done") } },
    )
}
