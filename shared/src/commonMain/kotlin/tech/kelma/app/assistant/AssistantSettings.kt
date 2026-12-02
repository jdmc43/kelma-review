package tech.kelma.app.assistant

import kotlinx.serialization.Serializable

@Serializable
internal enum class AssistantProvider { Kelma, Custom }

/**
 * Device-wide, non-secret assistant settings (kept in the device registry). Secrets — the kelma.tech
 * sign-in token and a custom endpoint's API key — live only in the operating-system credential vault.
 */
@Serializable
internal data class AssistantDeviceSettings(
    val provider: AssistantProvider = AssistantProvider.Kelma,
    val kelmaEndpoint: String = DefaultAssistantKelmaEndpoint,
    val kelmaEmail: String = "",
    val customBaseUrl: String = "",
    val customModel: String = "",
)

internal const val DefaultAssistantKelmaEndpoint = "https://kelma.tech/async"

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

internal fun customAssistantVaultKey(baseUrl: String): String = "assistant-custom:${baseUrl.trimEnd('/')}"
