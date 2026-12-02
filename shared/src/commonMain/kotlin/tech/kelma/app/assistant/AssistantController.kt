package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import tech.kelma.app.CredentialVault

/** Whether the chosen provider can answer, and what the learner must do first if not. */
internal data class AssistantConnection(
    val provider: AssistantProvider = AssistantProvider.Kelma,
    val destination: String = "",
    val signedInEmail: String? = null,
    /** null until checked with the server. */
    val consentAccepted: Boolean? = null,
    val customKeySaved: Boolean = false,
) {
    val ready: Boolean
        get() = when (provider) {
            AssistantProvider.Kelma -> signedInEmail != null
            AssistantProvider.Custom -> destination.isNotBlank()
        }
}

/**
 * Owns the assistant's settings, credentials and conversation for one collection. Vault and network
 * work runs on [io]; Compose observes [settings], [connection] and [session].
 */
internal class AssistantController(
    private val storage: AssistantSettingsStorage,
    private val vault: CredentialVault,
    collection: AssistantCollection,
    private val httpClient: HttpClient,
    private val io: CoroutineDispatcher,
    private val today: () -> String,
    /** Test seam: replaces the provider's client (the scripted model in UI tests). */
    private val modelOverride: AssistantModelClient? = null,
) {
    private val mutableSettings = MutableStateFlow(storage.loadAssistantSettings())
    val settings: StateFlow<AssistantDeviceSettings> = mutableSettings.asStateFlow()
    private val mutableConnection = MutableStateFlow(AssistantConnection())
    val connection: StateFlow<AssistantConnection> = mutableConnection.asStateFlow()
    private var kelmaToken: String? = null
    private var customKey: String? = null

    val session = AssistantSession(client = ::currentClient, collection = collection)

    /** Reads stored credentials (and, for Kelma, the consent state) so the screen knows what is missing. */
    suspend fun refresh() {
        val current = settings.value
        withContext(io) {
            kelmaToken = current.kelmaEmail.takeIf(String::isNotBlank)
                ?.let { vault.read(kelmaAssistantVaultKey(current.kelmaEndpoint, it)) }
            customKey = current.customBaseUrl.takeIf(String::isNotBlank)?.let { vault.read(customAssistantVaultKey(it)) }
        }
        publishConnection(consent = null)
        if (current.provider == AssistantProvider.Kelma) kelmaToken?.let { token -> checkConsent(token) }
    }

    suspend fun chooseProvider(provider: AssistantProvider) {
        save(settings.value.copy(provider = provider))
        refresh()
    }

    /** Signs in to kelma.tech and keeps only the returned token, in the vault. Returns an error or null. */
    suspend fun signIn(endpoint: String, email: String, password: String): String? = attempt {
        val base = endpoint.trim().trimEnd('/').ifBlank { DefaultAssistantKelmaEndpoint }
        require(base.startsWith("https://")) { "The Kelma server must start with https://" }
        val token = KelmaAssistantAccount(base, httpClient).signIn(email, password)
        val normalized = email.trim().lowercase()
        withContext(io) { vault.write(kelmaAssistantVaultKey(base, normalized), token) }
        save(settings.value.copy(provider = AssistantProvider.Kelma, kelmaEndpoint = base, kelmaEmail = normalized))
        refresh()
    }

    suspend fun signOut() {
        val current = settings.value
        withContext(io) {
            if (current.kelmaEmail.isNotBlank()) vault.delete(kelmaAssistantVaultKey(current.kelmaEndpoint, current.kelmaEmail))
        }
        save(current.copy(kelmaEmail = ""))
        refresh()
    }

    suspend fun acceptConsent(): String? = attempt {
        val token = kelmaToken ?: throw AssistantModelException(AssistantModelException.Kind.SignInRequired, "Sign in first.")
        KelmaAssistantAccount(settings.value.kelmaEndpoint, httpClient).acceptConsent(token)
        publishConnection(consent = true)
    }

    /** Saves a custom endpoint. A blank [apiKey] keeps the stored key; keyless local servers are allowed. */
    suspend fun saveCustom(baseUrl: String, model: String, apiKey: String): String? = attempt {
        val base = normalizeAssistantBaseUrl(baseUrl)
        require(model.isNotBlank()) { "Enter the model name, for example gpt-4.1-mini" }
        withContext(io) { if (apiKey.isNotBlank()) vault.write(customAssistantVaultKey(base), apiKey.trim()) }
        save(settings.value.copy(provider = AssistantProvider.Custom, customBaseUrl = base, customModel = model.trim()))
        refresh()
    }

    suspend fun forgetCustomKey() {
        val base = settings.value.customBaseUrl
        if (base.isNotBlank()) withContext(io) { vault.delete(customAssistantVaultKey(base)) }
        refresh()
    }

    private fun currentClient(): AssistantModelClient {
        modelOverride?.let { return it }
        val current = settings.value
        return when (current.provider) {
            AssistantProvider.Kelma -> KelmaAssistantClient(current.kelmaEndpoint, { kelmaToken }, httpClient)
            AssistantProvider.Custom -> {
                if (current.customBaseUrl.isBlank()) {
                    throw AssistantModelException(AssistantModelException.Kind.SignInRequired, "Set up your endpoint in the assistant settings.")
                }
                OpenAiCompatibleClient(current.customBaseUrl, current.customModel, { customKey }, httpClient, today)
            }
        }
    }

    private suspend fun checkConsent(token: String) {
        val accepted = try {
            KelmaAssistantAccount(settings.value.kelmaEndpoint, httpClient).consentAccepted(token)
        } catch (failure: AssistantModelException) {
            if (failure.kind == AssistantModelException.Kind.SignInRequired) {
                kelmaToken = null
                publishConnection(consent = null)
                return
            }
            null
        }
        publishConnection(consent = accepted)
    }

    private fun publishConnection(consent: Boolean?) {
        val current = settings.value
        mutableConnection.update { previous ->
            AssistantConnection(
                provider = current.provider,
                destination = when (current.provider) {
                    AssistantProvider.Kelma -> current.kelmaEndpoint.substringAfter("://").substringBefore('/')
                    AssistantProvider.Custom -> current.customBaseUrl.substringAfter("://").substringBefore('/')
                },
                signedInEmail = current.kelmaEmail.takeIf { kelmaToken != null && it.isNotBlank() },
                consentAccepted = consent ?: previous.consentAccepted.takeIf { kelmaToken != null },
                customKeySaved = customKey != null,
            )
        }
    }

    private suspend fun save(next: AssistantDeviceSettings) {
        withContext(io) { storage.saveAssistantSettings(next) }
        mutableSettings.value = next
    }

    private suspend fun attempt(block: suspend () -> Unit): String? = try {
        block()
        null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: AssistantModelException) {
        failure.message
    } catch (failure: IllegalArgumentException) {
        failure.message
    } catch (failure: IllegalStateException) {
        "Could not use the system credential store: ${failure.message ?: "unknown error"}"
    }
}
