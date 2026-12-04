package tech.kelma.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantModelOption
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.AssistantReasoning
import tech.kelma.app.assistant.matching
import tech.kelma.app.assistant.reasoningEffortLabel

/**
 * The model menu, the same control for every provider: the Kelma account's models (from the server, with
 * what each is good for, its price tier and whether the plan covers it), OpenRouter's tool-capable models
 * (searchable), or a custom endpoint's model name. Remembered per provider; the chat continues with it.
 */
@Composable
internal fun AssistantModelPicker(
    model: AssistantScreenModel,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    palette: AssistantPalette,
    modifier: Modifier = Modifier,
) {
    if (settings.provider == AssistantProvider.Custom) {
        CustomModelEditor(model, settings, palette, modifier)
        return
    }
    val controller = model.controller
    var reloads by remember { mutableIntStateOf(0) }
    var menu by remember(settings.provider) { mutableStateOf<Result<List<AssistantModelOption>>?>(null) }
    LaunchedEffect(settings.provider, connection.signedInEmail, reloads) { menu = controller.modelMenu() }
    var query by remember { mutableStateOf("") }
    val current = if (settings.provider == AssistantProvider.Kelma) settings.kelmaModel else settings.openRouterModel
    val options = menu?.getOrNull().orEmpty()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val reasoning = when (settings.provider) {
            AssistantProvider.OpenRouter -> settings.openRouterReasoning
            else -> options.firstOrNull { it.id == current && current.isNotEmpty() }?.reasoning
        }
        reasoning?.let { EffortChooser(it, connection.effort, palette) { effort -> model.scope.launch { controller.chooseEffort(effort) } } }
        val failure = menu?.exceptionOrNull()
        when {
            menu == null -> Text("Loading models…", color = palette.muted, fontSize = 13.sp)
            failure != null -> Row {
                Text(failure.message ?: "Could not load the models.", color = palette.bad, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { reloads++ }) { Text("Retry", color = palette.accent) }
            }
            else -> {
                if (options.size > 8) {
                    SettingsField("Search models", query, { query = it }, palette, placeholder = "gemini, claude, gpt…", tag = "assistant-model-search")
                }
                val matches = options.matching(query)
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("assistant-model-list")) {
                    items(matches, key = { it.id.ifEmpty { "automatic" } }) { option ->
                        ModelOptionRow(option, selected = option.id == current, palette) {
                            model.pane = null
                            model.scope.launch { controller.chooseModel(option) }
                        }
                        HorizontalDivider(color = palette.border)
                    }
                }
                if (matches.isEmpty()) Text("No model matches “$query”.", color = palette.muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun ModelOptionRow(option: AssistantModelOption, selected: Boolean, palette: AssistantPalette, onSelect: () -> Unit) {
    val facts = listOfNotNull(
        option.provider.takeIf(String::isNotBlank),
        priceTierLabel(option.priceTier),
        option.billing?.takeIf { option.ownKey }?.let { "your key: $it" },
        "thinks".takeIf { option.reasoning != null },
        "needs a Basic or Pro plan".takeIf { !option.allowed },
    )
    Column(
        Modifier.fillMaxWidth()
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .semantics { this.selected = selected }
            .testTag("assistant-model-${option.id.ifEmpty { "automatic" }}")
            .padding(vertical = 8.dp),
    ) {
        Text(
            option.name,
            color = when {
                selected -> palette.accent
                option.allowed -> palette.text
                else -> palette.muted
            },
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (option.detail.isNotBlank()) Text(option.detail, color = palette.secondary, fontSize = 12.sp)
        if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = palette.muted, fontSize = 12.sp)
    }
}

/** "Thinking: Default · Low · Medium · High" for a model that reasons; blank is the model's default. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EffortChooser(reasoning: AssistantReasoning, effort: String, palette: AssistantPalette, onChoose: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Thinking", color = palette.muted, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val default = reasoning.defaultEffort.takeIf(String::isNotBlank)?.let { "Default (${reasoningEffortLabel(it).lowercase()})" } ?: "Default"
            (listOf("" to default) + reasoning.efforts.map { it to reasoningEffortLabel(it) }).forEach { (value, label) ->
                FilterChip(
                    selected = effort == value,
                    onClick = { onChoose(value) },
                    label = { Text(label, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        labelColor = palette.secondary,
                        selectedContainerColor = palette.surfaceHigh,
                        selectedLabelColor = palette.accent,
                    ),
                    modifier = Modifier.testTag("assistant-effort-${value.ifEmpty { "default" }}"),
                )
            }
        }
    }
}

/** A custom endpoint's model is whatever the endpoint calls it; it must support tool calling. */
@Composable
private fun CustomModelEditor(model: AssistantScreenModel, settings: AssistantDeviceSettings, palette: AssistantPalette, modifier: Modifier) {
    var name by remember(settings.customModel) { mutableStateOf(settings.customModel) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "The model your endpoint should use. It must support tool (function) calling.",
            color = palette.secondary,
            fontSize = 13.sp,
        )
        SettingsField("Model", name, { name = it }, palette, placeholder = "gpt-4.1-mini", tag = "assistant-custom-model")
        Button(
            onClick = {
                model.pane = null
                model.scope.launch { model.controller.chooseModel(AssistantModelOption(name.trim(), name.trim())) }
            },
            enabled = name.isNotBlank() && name.trim() != settings.customModel,
            colors = accentButton(palette),
            modifier = Modifier.testTag("assistant-custom-model-save"),
        ) { Text("Use this model") }
    }
}

/** How quickly a model uses credit, as the menu shows it. */
internal fun priceTierLabel(tier: String?): String? = when (tier) {
    "free" -> "free"
    "low" -> "\$"
    "medium" -> "\$\$"
    "high" -> "\$\$\$"
    else -> null
}
