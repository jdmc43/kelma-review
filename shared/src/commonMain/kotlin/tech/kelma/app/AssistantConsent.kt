package tech.kelma.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantMediaKind
import tech.kelma.app.assistant.AssistantProvider

internal const val AssistantConsentText =
    "Kelma sends the text needed for your request — your messages and the cards the assistant looks up — to " +
        "Kelma infrastructure and the AI provider chosen for your account (for example OpenRouter, OpenAI or " +
        "Google). Pictures and audio you ask for are generated the same way and come back to this device. " +
        "Output may be inaccurate. Consent is saved to your Kelma account and can be withdrawn in Account " +
        "settings on kelma.tech."

/** The consent question for the chosen provider: its title and exactly what is sent where. */
internal fun assistantConsentQuestion(connection: AssistantConnection): Pair<String, String> {
    if (connection.provider == AssistantProvider.Kelma) return "Allow AI processing?" to AssistantConsentText
    val service = when (connection.provider) {
        AssistantProvider.OpenRouter -> if (connection.destination == "openrouter.ai") "OpenRouter" else "OpenRouter at ${connection.destination}"
        else -> connection.destination
    }
    val model = connection.chatModel.ifBlank { "the model you set up" }
    val receivers = if (connection.provider == AssistantProvider.OpenRouter) "$service and the provider of $model" else "$service ($model)"
    val media = buildList {
        if (AssistantMediaKind.Image in connection.media) add("a picture's description to ${connection.imageModel.ifBlank { "the image model" }}")
        if (AssistantMediaKind.Speech in connection.media) add("the text to speak to ${connection.speechModel.ifBlank { "the speech model" }}")
    }
    val mediaSentence = if (media.isEmpty()) "" else " When you ask for pictures or audio, it sends ${media.joinToString(" and ")}; the file comes back to this device."
    return "Send your requests to $service?" to
        "Kelma Review will send what you type and the cards the assistant reads (including the card you are studying) " +
        "from this device to $receivers.$mediaSentence Their terms and privacy policies apply; Kelma does not " +
        "receive these requests. Output may be inaccurate. You can withdraw this in the assistant settings."
}

/** Asks once per provider (Kelma: per account; OpenRouter and custom endpoints: per base URL on this device). */
@Composable
internal fun AssistantConsentDialog(model: AssistantScreenModel, connection: AssistantConnection) {
    if (!model.showConsent) return
    val (title, text) = assistantConsentQuestion(connection)
    AlertDialog(
        onDismissRequest = model::dismissConsent,
        modifier = Modifier.testTag("assistant-consent"),
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = model::allow, modifier = Modifier.testTag("assistant-consent-allow")) { Text("Allow") } },
        dismissButton = { TextButton(onClick = model::dismissConsent) { Text("Not now") } },
    )
}

/** Desktop settings: a dialog over the current view (the full screen or the review panel). */
@Composable
internal fun DesktopAssistantSettingsDialog(
    model: AssistantScreenModel,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    palette: AssistantPalette,
) {
    if (!model.showSettings) return
    AlertDialog(
        onDismissRequest = { model.showSettings = false },
        title = { Text("Assistant settings") },
        text = {
            Box(Modifier.verticalScroll(rememberScrollState())) {
                AssistantSettingsPanel(model.controller, settings, connection, model.defaultEmail, palette, Modifier.width(460.dp))
            }
        },
        confirmButton = { TextButton(onClick = { model.showSettings = false }) { Text("Done") } },
    )
}
