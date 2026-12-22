package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tech.kelma.app.assistant.AssistantConnection
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.OpenRouterBaseUrl

@Composable
internal fun AssistantSettingsPanel(
    controller: AssistantController,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    defaultEmail: String?,
    palette: AssistantPalette,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    fun run(action: suspend () -> String?) {
        if (working) return
        working = true
        message = null
        scope.launch {
            message = action()
            working = false
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Where the assistant runs", color = palette.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        ProviderChoice(
            "Kelma account",
            "Uses your kelma.tech plan (billed like the kelma.tech assistant).",
            settings.provider == AssistantProvider.Kelma,
            palette,
        ) { run { controller.chooseProvider(AssistantProvider.Kelma); null } }
        ProviderChoice(
            "OpenRouter (your own key)",
            "No Kelma account needed. Uses your OpenRouter key and credits; requests go straight from this device.",
            settings.provider == AssistantProvider.OpenRouter,
            palette,
            tag = "assistant-provider-openrouter",
        ) { run { controller.chooseProvider(AssistantProvider.OpenRouter); null } }
        var advanced by remember { mutableStateOf(settings.provider == AssistantProvider.Custom) }
        TextButton(onClick = { advanced = !advanced }, modifier = Modifier.testTag("assistant-advanced")) {
            Text(if (advanced) "Hide advanced" else "Advanced", color = palette.secondary)
        }
        if (advanced) {
            ProviderChoice(
                "Other OpenAI-compatible endpoint",
                "OpenAI, a self-hosted or local server. Requests go straight from this device.",
                settings.provider == AssistantProvider.Custom,
                palette,
                tag = "assistant-provider-custom",
            ) { run { controller.chooseProvider(AssistantProvider.Custom); null } }
        }
        HorizontalDivider(color = palette.border)
        when (settings.provider) {
            AssistantProvider.Kelma -> KelmaSection(controller, settings, connection, defaultEmail, palette, working, ::run)
            AssistantProvider.OpenRouter -> OpenRouterSection(controller, settings, connection, palette, advanced, working, ::run)
            AssistantProvider.Custom -> CustomSection(controller, settings, connection, palette, working, ::run)
        }
        if (working) CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp)
        message?.let { Text(it, color = palette.bad, fontSize = 13.sp, modifier = Modifier.testTag("assistant-settings-message")) }
    }
}

@Composable
private fun ProviderChoice(
    title: String,
    detail: String,
    selected: Boolean,
    palette: AssistantPalette,
    tag: String? = null,
    onSelect: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = palette.accent))
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = palette.secondary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun KelmaSection(
    controller: AssistantController,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    defaultEmail: String?,
    palette: AssistantPalette,
    working: Boolean,
    run: (suspend () -> String?) -> Unit,
) {
    val signedIn = connection.signedInEmail
    if (signedIn != null) {
        Text("Signed in to ${connection.destination} as $signedIn", color = palette.text, fontSize = 14.sp)
        when (connection.consentAccepted) {
            true -> Text("AI processing allowed for this account.", color = palette.secondary, fontSize = 13.sp)
            else -> {
                Text(AssistantConsentText, color = palette.secondary, fontSize = 13.sp, lineHeight = 18.sp)
                Button(onClick = { run { controller.acceptConsent() } }, enabled = !working, colors = accentButton(palette)) {
                    Text("Allow AI processing")
                }
            }
        }
        TextButton(onClick = { run { controller.signOut(); null } }, enabled = !working) { Text("Sign out of the assistant", color = palette.secondary) }
        return
    }
    var email by remember(defaultEmail) { mutableStateOf(settings.kelmaEmail.ifBlank { defaultEmail.orEmpty() }) }
    var password by remember { mutableStateOf("") }
    var endpoint by remember(settings.kelmaEndpoint) { mutableStateOf(settings.kelmaEndpoint) }
    Text(
        "Sign in once with your Kelma account, the one you use for kelma.tech and Kelma Immersion. Kelma Review " +
            "keeps only a sign-in token, in this device's keychain.",
        color = palette.secondary,
        fontSize = 13.sp,
    )
    val signIn = { run { controller.signIn(endpoint, email, password).also { if (it == null) password = "" } } }
    SettingsField("Email", email, { email = it }, palette, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
    SettingsField(
        "Password",
        password,
        { password = it },
        palette,
        secret = true,
        onDone = { if (!working && email.isNotBlank() && password.isNotBlank()) signIn() },
    )
    Button(
        onClick = signIn,
        enabled = !working && email.isNotBlank() && password.isNotBlank(),
        colors = accentButton(palette),
        modifier = Modifier.testTag("assistant-sign-in"),
    ) { Text("Sign in") }
    val providers = LocalProviderConfirm.current
    SignInProvider.entries.filter { it in providers.offered }.forEach { provider ->
        ProviderButton(provider, enabled = !working, tag = "assistant-sign-in-${provider.key}") {
            run {
                when (val answer = providers.confirm(provider)) {
                    is ProviderAnswer.Code -> controller.signInWithCode(answer.code)
                    is ProviderAnswer.Failed -> answer.message
                    is ProviderAnswer.Pending -> "That ${provider.label} account isn't on a Kelma account yet. Sign in to Kelma Review with it first."
                    ProviderAnswer.Cancelled -> null
                }
            }
        }
    }
    SettingsField("Kelma server", endpoint, { endpoint = it }, palette, keyboardType = KeyboardType.Uri)
}

@Composable
private fun CustomSection(
    controller: AssistantController,
    settings: AssistantDeviceSettings,
    connection: AssistantConnection,
    palette: AssistantPalette,
    working: Boolean,
    run: (suspend () -> String?) -> Unit,
) {
    var baseUrl by remember(settings.customBaseUrl) { mutableStateOf(settings.customBaseUrl.ifBlank { OpenRouterBaseUrl }) }
    var model by remember(settings.customModel) { mutableStateOf(settings.customModel) }
    var key by remember { mutableStateOf("") }
    Text(
        "The model must support tool (function) calling. The key is stored only in this device's keychain; " +
            "Kelma never sees these requests.",
        color = palette.secondary,
        fontSize = 13.sp,
    )
    SettingsField("Base URL", baseUrl, { baseUrl = it }, palette, placeholder = "https://api.openai.com/v1", keyboardType = KeyboardType.Uri)
    SettingsField("Model", model, { model = it }, palette, placeholder = "gpt-4.1-mini")
    SettingsField(
        if (connection.customKeySaved) "API key (saved; leave empty to keep)" else "API key",
        key,
        { key = it },
        palette,
        secret = true,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { run { controller.saveCustom(baseUrl, model, key).also { if (it == null) key = "" } } },
            enabled = !working && baseUrl.isNotBlank() && model.isNotBlank(),
            colors = accentButton(palette),
        ) { Text("Save") }
        if (connection.customKeySaved) {
            TextButton(onClick = { run { controller.forgetCustomKey(); null } }, enabled = !working) { Text("Forget key", color = palette.secondary) }
        }
    }
    ProviderConsentRow(connection.destination.ifBlank { "your endpoint" }, connection, palette, working) {
        run { controller.revokeConsent(); null }
    }
}

@Composable
internal fun SettingsField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    palette: AssistantPalette,
    secret: Boolean = false,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Default,
    onDone: (() -> Unit)? = null,
    tag: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { if (placeholder.isNotEmpty()) Text(placeholder, color = palette.muted) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else keyboardType,
            autoCorrectEnabled = false,
            imeAction = if (onDone != null) ImeAction.Done else imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = Modifier.fillMaxWidth().then(if (tag != null) Modifier.testTag(tag) else Modifier),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = palette.text,
            unfocusedTextColor = palette.text,
            focusedBorderColor = palette.accent,
            unfocusedBorderColor = palette.border,
            focusedLabelColor = palette.accent,
            unfocusedLabelColor = palette.muted,
            cursorColor = palette.accent,
        ),
    )
}

@Composable
internal fun accentButton(palette: AssistantPalette) =
    ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
