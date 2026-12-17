package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.words.Confusable
import tech.kelma.app.words.HardCardLemma
import tech.kelma.app.words.HardCardWords
import tech.kelma.app.words.ShownText
import tech.kelma.app.words.WordDisplay

/** The card's question and answer, and its sounds to play again. */
@Composable
internal fun HardCardAnswer(card: ReviewCard, colors: WordsColors, showAnswer: Boolean, onPlay: (CardMedia) -> Unit) {
    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(card.front, color = colors.primary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            if (showAnswer) {
                Text(
                    card.answerText(),
                    color = colors.primary,
                    fontSize = 18.sp,
                    modifier = Modifier.testTag("hard-card-answer"),
                )
            }
            val sounds = (card.frontAudio + if (showAnswer) card.backAudio else emptyList()).distinctBy { it.filename }
            if (sounds.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sounds.forEachIndexed { index, sound ->
                        val tag = Modifier.testTag("hard-card-play-$index")
                        OutlinedButton(onClick = { onPlay(sound) }, modifier = tag) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Text(if (sounds.size == 1) "Listen" else "Listen ${index + 1}")
                        }
                    }
                }
            }
        }
    }
}

/** The card's lemmas from the learner's word lists: forms, an example from another card, and look-alikes. */
@Composable
internal fun HardCardLemmas(words: HardCardWords, colors: WordsColors, desktop: Boolean) {
    words.lemmas.forEach { lemma ->
        val display = WordDisplay(lemma.language, KelmaWordScriptsState.of(lemma.language), null)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShownWord(display.show(lemma.headword, lemma.romanizations.headword), colors, 18)
                if (lemma.pos.isNotBlank()) Text(lemma.pos, color = colors.muted, fontSize = 13.sp)
            }
            WordFormsSection(lemma.forms, colors, desktop, display) { form -> lemma.romanizations.forms[form] }
            HardCardConfusables(lemma, display, colors)
        }
    }
    words.example?.let { example ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "Example from your cards",
                color = colors.secondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(example, color = colors.primary, fontSize = 15.sp, modifier = Modifier.testTag("hard-card-example"))
        }
    }
}

/** "Don't mix it up with": the learner's lemmas that look alike or mean the same, each with what it means. */
@Composable
private fun HardCardConfusables(lemma: HardCardLemma, display: WordDisplay, colors: WordsColors) {
    if (lemma.confusables.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag("hard-card-confusables")) {
        Text("Don't mix it up with", color = colors.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        lemma.confusables.forEach { other -> ConfusableRow(other, display.show(other.headword, other.roman), colors) }
    }
}

@Composable
private fun ConfusableRow(other: Confusable, shown: ShownText, colors: WordsColors) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.testTag("hard-card-confusable-${other.id}"),
    ) {
        ShownWord(shown, colors, 15, color = other.stage.color(colors))
        Text(other.meaning.ifBlank { "—" }, color = colors.primary, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(
            when {
                other.looksAlike && other.sameMeaning -> "looks and means alike"
                other.looksAlike -> "looks alike"
                else -> "same meaning"
            },
            color = colors.muted,
            fontSize = 12.sp,
        )
    }
}
