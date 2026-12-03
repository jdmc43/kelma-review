package tech.kelma.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.OpenRouterBaseUrl
import tech.kelma.app.assistant.OpenRouterModel
import tech.kelma.app.assistant.matching

/** How many search matches the picker lists at once; the search narrows the rest. */
private const val ModelPickerRows = 40

/**
 * OpenRouter with the learner's own key: works without any Kelma or KelmaSync account. The key goes
 * only to the OS vault; the base URL is OpenRouter's and is shown only under Advanced.
 */
@Composable
internal fun OpenRouterSection(
    controller: AssistantController,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    palette: AssistantPalette,
    advanced: Boolean,
    working: Boolean,
    run: (suspend () -> String?) -> Unit,
) {
    var key by remember { mutableStateOf("") }
    Text(
        "No Kelma account needed. Requests go straight from this device to OpenRouter and the model's provider, " +
            "billed to your OpenRouter account. Your key is kept only in this device's keychain.",
        color = palette.secondary,
        fontSize = 13.sp,
    )
    if (connection.openRouterKeySaved) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("OpenRouter key saved on this device.", color = palette.text, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(top = 10.dp))
            TextButton(
                onClick = { run { controller.removeOpenRouterKey(); null } },
                enabled = !working,
                modifier = Modifier.testTag("assistant-openrouter-remove-key"),
            ) { Text("Remove key", color = palette.secondary) }
        }
    } else {
        SettingsField("OpenRouter API key", key, { key = it }, palette, secret = true, placeholder = "sk-or-…", tag = "assistant-openrouter-key")
        Button(
            onClick = { run { controller.saveOpenRouterKey(key).also { if (it == null) key = "" } } },
            enabled = !working && key.isNotBlank(),
            colors = accentButton(palette),
            modifier = Modifier.testTag("assistant-openrouter-save-key"),
        ) { Text("Save key") }
    }
    OpenRouterModelPicker("Chat model", settings.openRouterModel, "assistant-openrouter", palette, controller::openRouterModels) {
        controller.chooseOpenRouterModel(it.id)
    }
    OpenRouterModelPicker("Image model (\"add a picture\")", settings.openRouterImageModel, "assistant-openrouter-image", palette, controller::openRouterImageModels) {
        controller.chooseOpenRouterImageModel(it.id)
    }
    OpenRouterModelPicker(
        "Speech model (\"add audio\")",
        listOf(settings.openRouterSpeechModel, settings.openRouterSpeechVoice.takeIf(String::isNotBlank)?.let { "voice $it" })
            .filterNotNull().joinToString(" · "),
        "assistant-openrouter-speech",
        palette,
        controller::openRouterSpeechModels,
    ) { controller.chooseOpenRouterSpeechModel(it) }
    ProviderConsentRow("OpenRouter", connection, palette, working) { run { controller.revokeConsent(); null } }
    if (advanced) {
        var baseUrl by remember(settings.openRouterBaseUrl) { mutableStateOf(settings.openRouterBaseUrl) }
        SettingsField("OpenRouter base URL", baseUrl, { baseUrl = it }, palette, keyboardType = KeyboardType.Uri, tag = "assistant-openrouter-base-url")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { run { controller.setOpenRouterBaseUrl(baseUrl) } },
                enabled = !working && baseUrl.trim().trimEnd('/') != settings.openRouterBaseUrl,
            ) { Text("Use this URL") }
            if (settings.openRouterBaseUrl != OpenRouterBaseUrl) {
                TextButton(onClick = { run { controller.setOpenRouterBaseUrl(OpenRouterBaseUrl) } }, enabled = !working) {
                    Text("Reset", color = palette.secondary)
                }
            }
        }
        Text("A key saved for one URL is never sent to another.", color = palette.muted, fontSize = 12.sp)
    }
}

/**
 * The current model plus a searchable list of OpenRouter's models (chat models that use tools, image or
 * speech models), loaded on demand. Test tags start with [tag].
 */
@Composable
private fun OpenRouterModelPicker(
    label: String,
    current: String,
    tag: String,
    palette: AssistantPalette,
    loadModels: suspend () -> Result<List<OpenRouterModel>>,
    onChoose: suspend (OpenRouterModel) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<OpenRouterModel>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    fun load() {
        loading = true
        failure = null
        scope.launch {
            loadModels()
                .onSuccess { models = it }
                .onFailure { failure = it.message ?: "Could not load OpenRouter's models." }
            loading = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Column(Modifier.weight(1f)) {
                Text(label, color = palette.muted, fontSize = 12.sp)
                Text(current, color = palette.text, fontSize = 14.sp, modifier = Modifier.testTag("$tag-model"))
            }
            TextButton(
                onClick = {
                    open = !open
                    if (open && models == null && !loading) load()
                },
                modifier = Modifier.testTag("$tag-choose-model"),
            ) { Text(if (open) "Close" else "Change", color = palette.accent) }
        }
        if (!open) return@Column
        when {
            loading -> Text("Loading OpenRouter's models…", color = palette.muted, fontSize = 13.sp)
            failure != null -> Row {
                Text(failure.orEmpty(), color = palette.bad, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = ::load) { Text("Retry", color = palette.accent) }
            }
            else -> {
                val all = models.orEmpty()
                SettingsField("Search models", query, { query = it }, palette, placeholder = "gemini, claude, gpt…", tag = "$tag-model-search")
                val matches = all.matching(query)
                Text(
                    "${matches.size} of ${all.size} models" +
                        if (matches.size > ModelPickerRows) " · showing $ModelPickerRows, search to narrow" else "",
                    color = palette.muted,
                    fontSize = 12.sp,
                )
                matches.take(ModelPickerRows).forEach { model ->
                    ModelRow(model, current == model.id || current.startsWith("${model.id} "), "$tag-model-${model.id}", palette) {
                        open = false
                        scope.launch { onChoose(model) }
                    }
                    HorizontalDivider(color = palette.border)
                }
            }
        }
    }
}

@Composable
private fun ModelRow(model: OpenRouterModel, selected: Boolean, tag: String, palette: AssistantPalette, onSelect: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .semantics { this.selected = selected }
            .testTag(tag)
            .padding(vertical = 6.dp),
    ) {
        Text(
            model.name,
            color = if (selected) palette.accent else palette.text,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        Text(listOfNotNull(model.id, model.priceLabel).joinToString(" · "), color = palette.muted, fontSize = 12.sp)
    }
}

/** "Sending to OpenRouter is allowed on this device · Revoke": the consent given on first use. */
@Composable
internal fun ProviderConsentRow(
    service: String,
    connection: AssistantConnection,
    palette: AssistantPalette,
    working: Boolean,
    onRevoke: () -> Unit,
) {
    if (connection.consentAccepted != true) return
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("Sending to $service is allowed on this device.", color = palette.secondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = onRevoke, enabled = !working, modifier = Modifier.testTag("assistant-revoke-consent")) {
            Text("Revoke", color = palette.secondary)
        }
    }
}
