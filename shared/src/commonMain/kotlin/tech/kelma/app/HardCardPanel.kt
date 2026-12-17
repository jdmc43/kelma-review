package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import tech.kelma.app.words.HardCardWords

private enum class HardCardStep { Study, Recall, Hint }

/**
 * Shown at a learning run's third Again ("Wait longer after repeated Agains", FSRS-7's policy v6): the card comes
 * back in 20 minutes, and this is the moment to commit it to memory. Study it (its answer, sounds, its lemmas' forms,
 * an example from another card, and the learner's lemmas it may be confused with), recall it once from memory (say
 * it, or type it and check), add a memory hint if one helps (kept on the note), then Got it.
 */
@Composable
internal fun HardCardPanel(
    card: ReviewCard,
    words: HardCardWords?,
    onSaveHint: suspend (String) -> String?,
    onClose: () -> Unit,
    desktop: Boolean = isDesktopApp,
) {
    val colors = WordsColors.of(desktop)
    val player = remember { createAudioPlayer() }
    DisposableEffect(player) { onDispose { player.close() } }
    var step by remember(card.id) { mutableStateOf(HardCardStep.Study) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = (if (desktop) Modifier.width(620.dp).heightIn(max = 760.dp) else Modifier.fillMaxSize())
                .testTag("hard-card-panel"),
            color = colors.background,
            shape = RoundedCornerShape(if (desktop) 16.dp else 0.dp),
            border = if (desktop) BorderStroke(1.dp, colors.border) else null,
        ) {
            Column(
                Modifier.padding(if (desktop) 22.dp else 16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (step) {
                    HardCardStep.Study -> StudyStep(card, words, colors, desktop, player::play) {
                        step = HardCardStep.Recall
                    }
                    HardCardStep.Recall -> RecallStep(card, words, colors, player::play) { step = HardCardStep.Hint }
                    HardCardStep.Hint -> HintStep(colors, onSaveHint, onClose)
                }
            }
        }
    }
}

@Composable
private fun StudyStep(
    card: ReviewCard,
    words: HardCardWords?,
    colors: WordsColors,
    desktop: Boolean,
    onPlay: (CardMedia) -> Unit,
    onReady: () -> Unit,
) {
    Text("Let's make this one stick", color = colors.primary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text(
        "You've missed it three times, so it comes back in 20 minutes. Take a moment with it now: " +
            "read it, listen to it, and notice what it isn't.",
        color = colors.secondary,
        fontSize = 14.sp,
    )
    HardCardAnswer(card, colors, showAnswer = true, onPlay = onPlay)
    words?.let { HardCardLemmas(it, colors, desktop) }
    Button(onClick = onReady, modifier = Modifier.fillMaxWidth().testTag("hard-card-ready")) {
        Text("I'm ready: test me")
    }
}

/** Once from memory: the answer hidden, said aloud or typed and checked; a miss shows it and lets them try again. */
@Composable
private fun RecallStep(
    card: ReviewCard,
    words: HardCardWords?,
    colors: WordsColors,
    onPlay: (CardMedia) -> Unit,
    onDone: () -> Unit,
) {
    var typed by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Boolean?>(null) }
    val lemmas = words?.lemmas.orEmpty().map { it.headword }
    Text("Now from memory", color = colors.primary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text("Without looking, say the answer aloud, or type it.", color = colors.secondary, fontSize = 14.sp)
    HardCardAnswer(card, colors, showAnswer = result == false, onPlay = onPlay)
    OutlinedTextField(
        value = typed,
        onValueChange = {
            typed = it
            if (result == false) result = null
        },
        label = { Text("Type it (optional)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("hard-card-recall"),
    )
    when (result) {
        true -> Text(
            "✓ That's it.",
            color = colors.accent,
            fontSize = 15.sp,
            modifier = Modifier.testTag("hard-card-right"),
        )
        false -> Text(
            "Not quite. Read it once more, then type it again.",
            color = KelmaColors.Bad,
            fontSize = 15.sp,
            modifier = Modifier.testTag("hard-card-wrong"),
        )
        null -> Unit
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (result == true) {
            Button(onClick = onDone, modifier = Modifier.testTag("hard-card-next")) { Text("Next") }
        } else {
            Button(
                onClick = { result = recallMatches(typed, card.answerText(), lemmas) },
                enabled = typed.isNotBlank(),
                modifier = Modifier.testTag("hard-card-check"),
            ) { Text("Check") }
            TextButton(onClick = onDone, modifier = Modifier.testTag("hard-card-said")) { Text("I said it") }
        }
    }
}

/** An optional memory hint, kept on the card's note (its answer side), then Got it. */
@Composable
private fun HintStep(colors: WordsColors, onSaveHint: suspend (String) -> String?, onClose: () -> Unit) {
    var hint by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Text("A memory hint", color = colors.primary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text(
        "A picture, a word it sounds like, a short story: anything that links it to what you know. " +
            "It's added to the card's answer side.",
        color = colors.secondary,
        fontSize = 14.sp,
    )
    OutlinedTextField(
        value = hint,
        onValueChange = { hint = it },
        label = { Text("Memory hint (optional)") },
        modifier = Modifier.fillMaxWidth().testTag("hard-card-hint"),
    )
    error?.let { Text(it, color = KelmaColors.Bad, fontSize = 13.sp) }
    Button(
        onClick = {
            if (hint.isBlank()) {
                onClose()
            } else {
                saving = true
                scope.launch {
                    val failed = onSaveHint(hint)
                    saving = false
                    if (failed == null) onClose() else error = failed
                }
            }
        },
        enabled = !saving,
        modifier = Modifier.fillMaxWidth().testTag("hard-card-got-it"),
    ) { Text(if (saving) "Saving…" else "Got it") }
}
