package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.help.BundledHelp
import tech.kelma.app.help.HelpTopic

/**
 * "How do I…?": the bundled help topics, searchable. A topic opens in place with its answer for this platform,
 * "Ask the assistant" (which can also do it) and buttons to the places it mentions. Works offline and without
 * an AI provider.
 */
@Composable
internal fun AssistantHelpPane(
    model: AssistantScreenModel,
    connection: AssistantConnection,
    palette: AssistantPalette,
    modifier: Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val topics = remember(query) { if (query.isBlank()) BundledHelp.topics else BundledHelp.search(query, limit = 8) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search help, e.g. import from Anki") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("assistant-help-search"),
        )
        if (topics.isEmpty()) {
            Text("Nothing in the help matches. Ask the assistant instead:", color = palette.secondary, fontSize = 13.sp)
            Button(onClick = { model.ask(query, connection) }, colors = accentButton(palette)) { Text("Ask “${query.trim()}”") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(topics, key = HelpTopic::id) { topic ->
                HelpTopicCard(topic, open = topic.id == openId, palette = palette, onToggle = {
                    openId = if (openId == topic.id) null else topic.id
                }) {
                    HelpTopicActions(topic, palette, onAsk = { model.ask(topic.question, connection) }, onOpen = model::open)
                }
            }
        }
    }
}

@Composable
private fun HelpTopicCard(
    topic: HelpTopic,
    open: Boolean,
    palette: AssistantPalette,
    onToggle: () -> Unit,
    actions: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("assistant-help-topic-${topic.id}"),
        color = if (open) palette.surfaceHigh else palette.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 12.dp, vertical = 10.dp)
                    .semantics { contentDescription = topic.question + if (open) ", open" else "" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(topic.question, Modifier.weight(1f), color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = palette.muted)
            }
            if (open) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(assistantMarkdown(topic.text(isDesktopApp)), color = palette.secondary, fontSize = 13.sp, lineHeight = 19.sp)
                    actions()
                }
            }
        }
    }
}

/** "Ask the assistant" first (it can also do it), then the places the answer mentions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HelpTopicActions(topic: HelpTopic, palette: AssistantPalette, onAsk: () -> Unit, onOpen: (AppPlace) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onAsk, colors = accentButton(palette), modifier = Modifier.testTag("assistant-help-ask")) {
            Text("Ask the assistant")
        }
        topic.places.forEach { place ->
            OutlinedButton(onClick = { onOpen(place) }, border = BorderStroke(1.dp, palette.border)) {
                Text(place.title, color = palette.text)
            }
        }
    }
}

/** Opens "How do I…?" from the chat's header. */
@Composable
internal fun AssistantHelpButton(model: AssistantScreenModel, palette: AssistantPalette, iconSize: Dp = 20.dp) {
    IconButton(onClick = { model.pane = AssistantPane.Help }, modifier = Modifier.testTag("assistant-help")) {
        Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = "How do I…?", tint = palette.secondary, modifier = Modifier.size(iconSize))
    }
}

/**
 * Opens the assistant on "How do I…?": the review's panel while studying, otherwise the Assistant screen. For
 * entry points outside the assistant, such as Help and the guided review's last step. Null without an assistant.
 */
@Composable
internal fun rememberOpenAssistantHelp(): (() -> Unit)? {
    val assistant = LocalReviewAssistant.current ?: return null
    val open = LocalOpenAssistant.current ?: return null
    return remember(assistant, open) {
        {
            assistant.model.pane = AssistantPane.Help
            open()
        }
    }
}
