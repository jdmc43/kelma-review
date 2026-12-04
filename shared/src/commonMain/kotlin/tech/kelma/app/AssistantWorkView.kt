package tech.kelma.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.assistant.AssistantEntry
import tech.kelma.app.assistant.AssistantStep

/**
 * "Thinking…" above a reply: the model's thoughts and its steps, open while the turn runs and folded to
 * "Thought for 6 s · 2 steps" when done. [expanded] is the learner's choice, null to follow the turn.
 */
@Composable
internal fun AssistantWorkView(work: AssistantEntry.Work, expanded: Boolean?, onToggle: () -> Unit, palette: AssistantPalette) {
    if (work.steps.isEmpty() && !work.live) return
    val open = expanded ?: work.live
    Column(Modifier.testTag("assistant-work-${work.key}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.clickable(role = Role.Button, onClick = onToggle)
                .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
                .testTag("assistant-work-toggle")
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (work.live) {
                CircularProgressIndicator(Modifier.size(14.dp), color = palette.accent, strokeWidth = 2.dp)
            } else {
                Icon(
                    if (open) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = palette.muted,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(if (work.live) "Thinking…" else work.summary, color = palette.muted, fontSize = 13.sp)
        }
        if (open) {
            Column(Modifier.padding(start = 22.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                work.steps.forEach { step -> WorkStep(step, palette) }
            }
        }
    }
}

@Composable
private fun WorkStep(step: AssistantStep, palette: AssistantPalette) {
    when (step) {
        is AssistantStep.Thought -> Text(
            assistantMarkdown(step.text.trim()),
            color = palette.muted,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            modifier = Modifier.testTag("assistant-thought"),
        )
        is AssistantStep.Tool -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            when {
                step.running -> CircularProgressIndicator(Modifier.size(12.dp), color = palette.muted, strokeWidth = 1.5.dp)
                else -> Icon(
                    if (step.text.startsWith("Prepared")) Icons.Rounded.Edit else Icons.Rounded.Search,
                    contentDescription = null,
                    tint = palette.muted,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(step.text, color = palette.muted, fontSize = 12.sp, modifier = Modifier.testTag("assistant-step"))
        }
    }
}
