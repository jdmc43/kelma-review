package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update

/**
 * A note a plugin asks the Add screen to show: applied once to the open screen, then cleared. A new note shows just
 * these fields and tags; otherwise the fields and tags given replace the screen's ([append]: are added to them),
 * and the others stay.
 */
class AddPrefill internal constructor(
    val deck: String?,
    val notetypeId: Long?,
    val fields: Map<String, String>,
    val tags: List<String>,
    val newNote: Boolean = true,
    val append: Boolean = false,
)

/**
 * Carries out what plugins ask of the screens: opens each place they ask for, carries out their app-wide requests
 * ([carryOut]; the reviewer takes its own), and shows their questions in turn. It tells them which [screen] shows,
 * and the [accounts] on this device.
 */
@Composable
internal fun PluginUiHost(
    ui: PluginUi,
    screen: String,
    open: (AppPlace) -> Unit,
    accounts: List<LocalAccountChoice> = emptyList(),
    activeAccount: LocalAccountChoice? = null,
    carryOut: (PluginRequest) -> Unit,
) {
    val currentOpen by rememberUpdatedState(open)
    val currentCarryOut by rememberUpdatedState(carryOut)
    SideEffect { ui.shown.update { it.copy(screen = screen, accounts = accounts, activeAccount = activeAccount) } }
    LaunchedEffect(ui) { ui.places.collect { currentOpen(it) } }
    LaunchedEffect(ui) { ui.requests.filter { it !is PluginRequest.Reviewer }.collect { currentCarryOut(it) } }
    val questions by ui.questions.collectAsState()
    questions.firstOrNull()?.let { question -> PluginQuestionDialog(question) { ui.answer(question, it) } }
}

/** A plugin's question: its title and message, who asks, and its choices. Dismissing it answers nothing. */
@Composable
private fun PluginQuestionDialog(question: PluginQuestion, onAnswer: (String?) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(null) },
        modifier = Modifier.testTag("plugin-question"),
        title = { Text(question.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (question.message.isNotBlank()) Text(question.message)
                Text(
                    "Asked by the plugin ${question.pluginName}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                question.choices.forEachIndexed { index, choice ->
                    TextButton(
                        onClick = { onAnswer(choice) },
                        modifier = Modifier.testTag("plugin-question-choice-$index"),
                    ) {
                        Text(choice)
                    }
                }
            }
        },
    )
}
