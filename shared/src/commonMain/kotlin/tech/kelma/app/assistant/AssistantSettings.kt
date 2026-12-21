package tech.kelma.app.assistant

import tech.kelma.app.CredentialVault
import io.ktor.http.Url
import io.ktor.http.protocolWithAuthority
import kotlinx.serialization.Serializable

/**
 * Where the assistant's model runs. [OpenRouter] needs no Kelma or KelmaSync account: the learner's own
 * OpenRouter key goes straight from this device to OpenRouter. [Custom] is the generic OpenAI-compatible
 * endpoint, offered under Advanced.
 */
@Serializable
internal enum class AssistantProvider { Kelma, OpenRouter, Custom }

/**
 * Device-wide, non-secret assistant settings (kept in the device registry). Secrets — the kelma.tech
 * sign-in token, the OpenRouter key and a custom endpoint's API key — live only in the operating-system
 * credential vault, never here.
 */
@Serializable
internal data class AssistantDeviceSettings(
    val provider: AssistantProvider = AssistantProvider.Kelma,
    val kelmaEndpoint: String = DefaultAssistantKelmaEndpoint,
    val kelmaEmail: String = "",
    /** The assistant's sign-in came with the account's own (Continue with Apple / Google): signing out ends it too. */
    val kelmaFromAccount: Boolean = false,
    /** The Kelma model menu's choice (blank: Automatic, the account's kelma.tech choice) and its reasoning effort. */
    val kelmaModel: String = "",
    val kelmaEffort: String = "",
    val openRouterBaseUrl: String = OpenRouterBaseUrl,
    val openRouterModel: String = DefaultOpenRouterModel,
    /** How the chosen OpenRouter model reasons (from the catalogue when it was picked) and the effort chosen (blank: its default). */
    val openRouterReasoning: AssistantReasoning? = DefaultOpenRouterReasoning,
    val openRouterEffort: String = "",
    val openRouterImageModel: String = DefaultOpenRouterImageModel,
    val openRouterSpeechModel: String = DefaultOpenRouterSpeechModel,
    val openRouterSpeechVoice: String = DefaultOpenRouterSpeechVoice,
    val customBaseUrl: String = "",
    val customModel: String = "",
    /**
     * Third-party services the learner allowed to receive assistant requests from this device, one entry
     * per provider and base URL ([consentKey]). The Kelma provider's consent lives on the Kelma account.
     */
    val providerConsents: Set<String> = emptySet(),
) {
    /** The consent entry for the chosen third-party provider; null for Kelma (account-level consent). */
    val consentKey: String?
        get() = when (provider) {
            AssistantProvider.Kelma -> null
            AssistantProvider.OpenRouter -> "openrouter:${openRouterBaseUrl.trimEnd('/')}"
            AssistantProvider.Custom -> customBaseUrl.takeIf(String::isNotBlank)?.let { "custom:${it.trimEnd('/')}" }
        }
}

internal const val DefaultAssistantKelmaEndpoint = "https://kelma.tech/async"

/**
 * Where "Plans" goes: the pricing section of the Kelma site that serves the account's API. Kelma's own is
 * kelmaimmersion.com (kelma.tech's front page is the company's, without prices).
 */
internal fun kelmaPlansUrl(endpoint: String): String {
    val origin = endpoint.trim().takeIf { "://" in it }?.let { runCatching { Url(it) }.getOrNull() }
        ?.takeIf { it.host.isNotBlank() && it.protocol.name.startsWith("http") }
    if (origin == null || origin.host == "kelma.tech") return "https://kelmaimmersion.com/#pricing"
    return "${origin.protocolWithAuthority}/#pricing"
}

internal interface AssistantSettingsStorage {
    fun loadAssistantSettings(): AssistantDeviceSettings

    fun saveAssistantSettings(settings: AssistantDeviceSettings)
}

internal class InMemoryAssistantSettingsStorage(
    private var settings: AssistantDeviceSettings = AssistantDeviceSettings(),
) : AssistantSettingsStorage {
    override fun loadAssistantSettings() = settings

    override fun saveAssistantSettings(settings: AssistantDeviceSettings) {
        this.settings = settings
    }
}

internal fun kelmaAssistantVaultKey(endpoint: String, email: String): String =
    "assistant-kelma:${endpoint.trimEnd('/')}:${email.trim().lowercase()}"

/**
 * The account signed in with Apple or Google, which has no password to give the assistant: kelma.tech's token from that
 * sign-in signs the assistant in too, unless it already uses a Kelma account of its own.
 */
internal fun keepKelmaToken(storage: AssistantSettingsStorage, vault: CredentialVault, email: String, token: String) {
    val normalized = email.trim().lowercase()
    val current = storage.loadAssistantSettings()
    val inUse = current.kelmaEmail.takeIf(String::isNotBlank)
        ?.let { it != normalized && vault.read(kelmaAssistantVaultKey(current.kelmaEndpoint, it)) != null } == true
    if (token.isBlank() || normalized.isBlank() || inUse) return
    vault.write(kelmaAssistantVaultKey(DefaultAssistantKelmaEndpoint, normalized), token)
    storage.saveAssistantSettings(
        current.copy(kelmaEndpoint = DefaultAssistantKelmaEndpoint, kelmaEmail = normalized, kelmaFromAccount = true),
    )
}

/** This account left the device: its kelma.tech token goes too. Only signing out keeps one the assistant asked for itself. */
internal fun forgetKelmaToken(storage: AssistantSettingsStorage, vault: CredentialVault, email: String, signedOutOnly: Boolean) {
    val normalized = email.trim().lowercase()
    val current = storage.loadAssistantSettings()
    if (current.kelmaEmail != normalized || (signedOutOnly && !current.kelmaFromAccount)) return
    vault.delete(kelmaAssistantVaultKey(current.kelmaEndpoint, normalized))
    storage.saveAssistantSettings(current.copy(kelmaEmail = "", kelmaFromAccount = false))
}

internal fun customAssistantVaultKey(baseUrl: String): String = "assistant-custom:${baseUrl.trimEnd('/')}"

/**
 * The OpenRouter key is bound to its base URL: changing the URL under Advanced never sends a key saved
 * for openrouter.ai to another host; the learner enters a key for the new URL.
 */
internal fun openRouterVaultKey(baseUrl: String): String = "assistant-openrouter:${baseUrl.trimEnd('/')}"
