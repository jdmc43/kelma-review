package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import tech.kelma.app.words.PathAdds
import tech.kelma.app.words.PathCard
import tech.kelma.app.words.PathDeck
import tech.kelma.app.words.PathLanguages
import tech.kelma.app.words.PathPlan
import tech.kelma.app.words.lexiconLanguage

/** The open collection's learning paths; null without word data. */
internal val LocalLearningPaths = staticCompositionLocalOf<LearningPaths?> { null }

/** Adding a note to a path's deck: what it needs is added with it, after asking when that is many cards. */
@Stable
internal class PathAdding(private val paths: LearningPaths) {
    var question by mutableStateOf<PathQuestion?>(null)
        private set
    private var last: PathAdded? = null

    /** Adds the note through its deck's path and returns how many cards it has; null when the deck is in no path. */
    suspend fun save(draft: NewNoteDraft): Int? {
        last = null
        val (decks, plan) = paths.plan(draft) ?: return null
        val take = if (plan.asks) ask(plan) else plan.add
        return paths.add(draft, decks, plan, take).also { last = it }.cards
    }

    private suspend fun ask(plan: PathPlan): List<PathCard> {
        val answer = CompletableDeferred<List<PathCard>>()
        question = PathQuestion(plan) { answer.complete(it) }
        return try {
            answer.await()
        } finally {
            question = null
        }
    }

    /** The last save, in words, with how to take it back. */
    fun notice(): AddedNotice? = last?.let { added -> AddedNotice(added.words()) { paths.undo(added.undo) } }
}

internal class PathQuestion(val plan: PathPlan, val answer: (List<PathCard>) -> Unit)

/** "Added to Sentences, after 3 cards to learn first: Present: ich, kaufen, gestern" */
internal fun PathAdded.words(): String {
    val deck = deckName.substringAfterLast("::")
    val what = if (cards > 1) "Added $cards cards to $deck" else "Added to $deck"
    if (first.isEmpty()) return what
    val named = first.take(3).joinToString(", ") { it.title } + if (first.size > 3) " and ${first.size - 3} more" else ""
    return "$what, after ${first.size} to learn first: $named"
}

/** A card that needs more than [PathAdds] others: all of them, the most basic, or none. */
@Composable
internal fun PathQuestionDialog(question: PathQuestion) {
    val add = question.plan.add
    AlertDialog(
        onDismissRequest = { question.answer(emptyList()) },
        modifier = Modifier.testTag("path-question"),
        title = { Text("${add.size} things to learn first") },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                Text("This ${if (question.plan.deck == PathDeck.Sentences) "sentence" else "word"} uses these, and you have no cards for them. It waits until you've learned the ones you add.")
                add.forEach { card ->
                    Text(if (card.deck == PathDeck.Grammar) card.title else "${card.front}  ${card.back}", fontSize = 14.sp)
                }
            }
        },
        confirmButton = { Button(onClick = { question.answer(add) }) { Text("Add all ${add.size}") } },
        dismissButton = {
            FlowRow {
                TextButton(onClick = { question.answer(emptyList()) }) { Text("Just this card") }
                TextButton(onClick = { question.answer(add.take(PathAdds)) }) { Text("The first $PathAdds") }
            }
        },
    )
}

private const val SentencesAtOnce = 5

/** Words' learning path for a language: starting one, how far along the learner is, and more sentences. */
@Composable
internal fun LearningPathPanel(language: String, colors: WordsColors, modifier: Modifier = Modifier) {
    val paths = LocalLearningPaths.current ?: return
    if (PathLanguages.none { it.code == language }) return
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) }
    var decks by remember(language) { mutableStateOf<PathDecks?>(null) }
    var progress by remember(language) { mutableStateOf<PathProgress?>(null) }
    var message by remember(language) { mutableStateOf<String?>(null) }
    var undo by remember(language) { mutableStateOf<PathChange?>(null) }
    var busy by remember(language) { mutableStateOf(false) }
    var starting by remember(language) { mutableStateOf(false) }
    val name = lexiconLanguage(language)?.english ?: language

    fun run(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        undo = null
        scope.launch {
            try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                message = failure.message ?: "That didn't work. Try again."
            } finally {
                busy = false
                version++
            }
        }
    }
    LaunchedEffect(paths, language, version) {
        decks = paths.ofLanguage(language)
        progress = decks?.takeIf { paths.ready(language) }?.let { runCatching { paths.progress(language) }.getOrNull() }
    }

    val path = decks
    val said = progress
    Surface(color = colors.surface, shape = kelmaRounded(14.dp), modifier = modifier.fillMaxWidth().testTag("learning-path")) {
        FlowRow(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.weight(1f).widthIn(min = 220.dp).align(Alignment.CenterVertically), Arrangement.spacedBy(3.dp)) {
                Text(if (path == null) "Learning path" else "Learning path: ${path.root}", color = colors.primary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    when {
                        path == null -> "Add a word or a sentence, and Kelma adds the grammar and words to learn first."
                        message != null -> message.orEmpty()
                        said == null -> "Cards you add to it bring the words and grammar you need to learn first."
                        else -> "Grammar: ${said.known} of ${said.total} known" + if (said.learning > 0) ", ${said.learning} being learned" else ""
                    },
                    color = colors.secondary, fontSize = 13.sp,
                )
                if (path == null) message?.let { Text(it, color = colors.primary, fontSize = 13.sp) }
            }
            Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically) {
                if (path == null) {
                    OutlinedButton(onClick = { starting = true }, enabled = !busy, modifier = Modifier.testTag("path-start")) {
                        Text(if (busy) "Starting…" else "Start a $name path")
                    }
                } else {
                    val change = undo
                    if (change != null) {
                        TextButton(onClick = { run { paths.undo(change); message = "Taken back" } }, enabled = !busy) { Text("Undo") }
                    } else {
                        TextButton(onClick = { run { paths.stop(language); message = "Stopped. Your decks and cards stay." } }, enabled = !busy) { Text("Stop") }
                    }
                    OutlinedButton(
                        onClick = {
                            run {
                                val added = paths.addSentences(language, SentencesAtOnce)
                                message = added?.words() ?: "There are no more sentences in the $name course."
                                undo = added?.undo
                            }
                        },
                        enabled = !busy, modifier = Modifier.testTag("path-sentences"),
                    ) { Text(if (busy) "Adding…" else "Add $SentencesAtOnce sentences") }
                }
            }
        }
    }
    if (starting) {
        StartPathDialog(name, onDismiss = { starting = false }) { root ->
            starting = false
            run {
                val known = paths.start(language, root)
                message = if (known > 0) "Started. Your cards already use $known of its grammar points, so they count as known." else "Started."
            }
        }
    }
}

@Composable
private fun StartPathDialog(language: String, onDismiss: () -> Unit, onStart: (String) -> Unit) {
    var root by remember { mutableStateOf(language) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start a $language path") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Its Grammar, Vocabulary and Sentences decks go in this deck. Cards already there stay where they are.")
                OutlinedTextField(root, { root = it }, singleLine = true, label = { Text("Deck") }, modifier = Modifier.fillMaxWidth().testTag("path-deck"))
            }
        },
        confirmButton = { Button(onClick = { onStart(root.trim()) }, enabled = root.isNotBlank(), modifier = Modifier.testTag("path-start-confirm")) { Text("Start") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
