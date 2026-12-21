package tech.kelma.app.assistant

import tech.kelma.app.CollectionAccess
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
    /**
     * Whether the learner allowed the provider to process requests: the Kelma account's AI consent (null
     * until checked with the server), or this device's consent for OpenRouter or a custom endpoint.
     */
    val consentAccepted: Boolean? = null,
    val customKeySaved: Boolean = false,
    val openRouterKeySaved: Boolean = false,
    /** The model the provider sends chat requests to (OpenRouter and custom endpoints). */
    val chatModel: String = "",
    /** What the provider can generate, and with which models (OpenRouter). */
    val media: Set<AssistantMediaKind> = emptySet(),
    val imageModel: String = "",
    val speechModel: String = "",
    /** What the chat header's model menu shows, and the chosen reasoning effort (blank: the model's default). */
    val modelLabel: String = "",
    val effort: String = "",
) {
    val ready: Boolean
        get() = when (provider) {
            AssistantProvider.Kelma -> signedInEmail != null
            AssistantProvider.OpenRouter -> openRouterKeySaved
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
    collection: CollectionAccess,
    private val httpClient: HttpClient,
    private val io: CoroutineDispatcher,
    private val today: () -> String,
    /** Where chats are kept (this collection's database); tests may leave them unsaved. */
    private val chats: AssistantChatStore = NoAssistantChats,
    /** Test seams: replace the provider's clients (the scripted model and a fake media client). */
    private val modelOverride: AssistantModelClient? = null,
    private val mediaOverride: AssistantMediaClient? = null,
) {
    private val mutableSettings = MutableStateFlow(storage.loadAssistantSettings())
    val settings: StateFlow<AssistantDeviceSettings> = mutableSettings.asStateFlow()
    private val mutableConnection = MutableStateFlow(AssistantConnection())
    val connection: StateFlow<AssistantConnection> = mutableConnection.asStateFlow()
    private var kelmaToken: String? = null
    private var customKey: String? = null
    private var openRouterKey: String? = null

    val session = AssistantSession(client = ::currentClient, collection = collection, media = ::currentMedia, chats = chats)

    /** Reads stored credentials (and, for Kelma, the consent state) so the screen knows what is missing. */
    suspend fun refresh() {
        val current = settings.value
        withContext(io) {
            kelmaToken = current.kelmaEmail.takeIf(String::isNotBlank)
                ?.let { vault.read(kelmaAssistantVaultKey(current.kelmaEndpoint, it)) }
            customKey = current.customBaseUrl.takeIf(String::isNotBlank)?.let { vault.read(customAssistantVaultKey(it)) }
            openRouterKey = vault.read(openRouterVaultKey(current.openRouterBaseUrl))?.takeIf(String::isNotBlank)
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
        keepSignIn(base, email, token)
    }

    /** The same with Apple or Google: kelma.tech's one-time code from that sign-in. */
    suspend fun signInWithCode(code: String): String? = attempt {
        val (email, token) = KelmaAssistantAccount(DefaultAssistantKelmaEndpoint, httpClient).redeem(code)
        keepSignIn(DefaultAssistantKelmaEndpoint, email, token)
    }

    private suspend fun keepSignIn(base: String, email: String, token: String) {
        val normalized = email.trim().lowercase()
        withContext(io) { vault.write(kelmaAssistantVaultKey(base, normalized), token) }
        save(settings.value.copy(provider = AssistantProvider.Kelma, kelmaEndpoint = base, kelmaEmail = normalized, kelmaFromAccount = false))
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

    /**
     * Records the learner's consent for the chosen provider: on the Kelma account, or on this device for
     * OpenRouter and custom endpoints (per provider and base URL, until revoked).
     */
    suspend fun acceptConsent(): String? = attempt {
        val current = settings.value
        val key = current.consentKey
        if (key != null) {
            save(current.copy(providerConsents = current.providerConsents + key))
            publishConnection(consent = null)
            return@attempt
        }
        val token = kelmaToken ?: throw AssistantModelException(AssistantModelException.Kind.SignInRequired, "Sign in first.")
        KelmaAssistantAccount(current.kelmaEndpoint, httpClient).acceptConsent(token)
        publishConnection(consent = true)
    }

    /** Withdraws this device's consent for the chosen third-party provider; the next message asks again. */
    suspend fun revokeConsent() {
        val current = settings.value
        val key = current.consentKey ?: return
        save(current.copy(providerConsents = current.providerConsents - key))
        publishConnection(consent = null)
    }

    /** Saves a custom endpoint. A blank [apiKey] keeps the stored key; keyless local servers are allowed. */
    suspend fun saveCustom(baseUrl: String, model: String, apiKey: String): String? = attempt {
        val base = normalizeAssistantBaseUrl(baseUrl)
        require(model.isNotBlank()) { "Enter the model name, for example gpt-4.1-mini" }
        withContext(io) { if (apiKey.isNotBlank()) vault.write(customAssistantVaultKey(base), apiKey.trim()) }
        save(settings.value.copy(provider = AssistantProvider.Custom, customBaseUrl = base, customModel = model.trim()))
        refresh()
    }

    /**
     * Checks the key with OpenRouter, then stores it only in the vault and switches to OpenRouter. The key
     * is never written to settings, the collection database or a log.
     */
    suspend fun saveOpenRouterKey(apiKey: String): String? = attempt {
        val key = apiKey.trim()
        require(key.isNotEmpty()) { "Paste your OpenRouter API key." }
        val base = settings.value.openRouterBaseUrl
        OpenRouterCatalog(base, httpClient).checkKey(key)
        withContext(io) { vault.write(openRouterVaultKey(base), key) }
        save(settings.value.copy(provider = AssistantProvider.OpenRouter))
        refresh()
    }

    suspend fun removeOpenRouterKey() {
        withContext(io) { vault.delete(openRouterVaultKey(settings.value.openRouterBaseUrl)) }
        refresh()
    }

    /** Advanced: another OpenRouter-compatible base URL. A key saved for the old URL is not used for it. */
    suspend fun setOpenRouterBaseUrl(baseUrl: String): String? = attempt {
        val base = normalizeAssistantBaseUrl(baseUrl.ifBlank { OpenRouterBaseUrl })
        save(settings.value.copy(openRouterBaseUrl = base))
        refresh()
    }

    suspend fun chooseOpenRouterImageModel(modelId: String) {
        val id = modelId.trim()
        if (id.isEmpty()) return
        save(settings.value.copy(openRouterImageModel = id))
        refresh()
    }

    /** Speech voices are per model: a newly chosen model starts with its first listed voice. */
    suspend fun chooseOpenRouterSpeechModel(model: OpenRouterModel) {
        val voice = when {
            model.id == DefaultOpenRouterSpeechModel -> DefaultOpenRouterSpeechVoice
            else -> model.voices.firstOrNull().orEmpty()
        }
        save(settings.value.copy(openRouterSpeechModel = model.id, openRouterSpeechVoice = voice))
        refresh()
    }

    /**
     * The chat header's model menu for the chosen provider: the models the Kelma account may use (after
     * "Automatic", its kelma.tech choice), or OpenRouter's tool-capable models. A custom endpoint has no list;
     * its model name is edited instead.
     */
    suspend fun modelMenu(): Result<List<AssistantModelOption>> {
        val current = settings.value
        return when (current.provider) {
            AssistantProvider.Kelma -> attemptResult {
                val token = kelmaToken ?: throw AssistantModelException(AssistantModelException.Kind.SignInRequired, "Sign in to kelma.tech first.")
                val models = KelmaAssistantAccount(current.kelmaEndpoint, httpClient).models(token)
                val automatic = models.firstOrNull { it.isDefault }
                listOf(
                    AssistantModelOption(
                        id = "",
                        name = AutomaticModelLabel,
                        detail = automatic?.let { "Your kelma.tech choice: ${it.name}" } ?: "The model chosen for your account on kelma.tech",
                    ),
                ) + models
            }
            AssistantProvider.OpenRouter -> catalog { toolModels() }.map { list -> list.map(OpenRouterModel::option) }
            AssistantProvider.Custom -> Result.success(emptyList())
        }
    }

    /** Remembers [option] for the chosen provider; the chat continues with it. A new model starts at its default effort. */
    suspend fun chooseModel(option: AssistantModelOption) {
        val current = settings.value
        save(
            when (current.provider) {
                AssistantProvider.Kelma -> current.copy(kelmaModel = option.id, kelmaEffort = "")
                AssistantProvider.OpenRouter -> if (option.id.isBlank()) {
                    current
                } else {
                    current.copy(openRouterModel = option.id, openRouterReasoning = option.reasoning, openRouterEffort = "")
                }
                AssistantProvider.Custom -> current.copy(customModel = option.id.trim().ifBlank { current.customModel })
            },
        )
        publishConnection(consent = null)
    }

    /** The reasoning effort for the chosen model (blank: its default). */
    suspend fun chooseEffort(effort: String) {
        val current = settings.value
        save(
            when (current.provider) {
                AssistantProvider.Kelma -> current.copy(kelmaEffort = effort)
                AssistantProvider.OpenRouter -> current.copy(openRouterEffort = effort)
                AssistantProvider.Custom -> current
            },
        )
        publishConnection(consent = null)
    }

    /** Saved chats, newest first, for the history list. */
    suspend fun chats(query: String = ""): Result<List<AssistantChatSummary>> = attemptResult { chats.list(query) }

    suspend fun openChat(id: String): Boolean = session.open(id)

    /** Renames a saved chat; returns an error or null. */
    suspend fun renameChat(id: String, title: String): String? = failureMessage { chats.rename(id, title) }

    /** Deletes a saved chat; deleting the open one starts a new chat. */
    suspend fun deleteChat(id: String): String? = failureMessage {
        chats.delete(id)
        if (session.state.value.chatId == id) session.reset()
    }

    suspend fun deleteAllChats(): String? = failureMessage {
        chats.deleteAll()
        session.reset()
    }

    private suspend fun failureMessage(block: suspend () -> Unit): String? =
        attemptResult(block).exceptionOrNull()?.let { it.message ?: "Could not change the saved chats." }

    suspend fun openRouterImageModels(): Result<List<OpenRouterModel>> = catalog { imageModels() }

    suspend fun openRouterSpeechModels(): Result<List<OpenRouterModel>> = catalog { speechModels() }

    private suspend fun catalog(read: suspend OpenRouterCatalog.() -> List<OpenRouterModel>) =
        attemptResult { OpenRouterCatalog(settings.value.openRouterBaseUrl, httpClient).read() }

    suspend fun forgetCustomKey() {
        val base = settings.value.customBaseUrl
        if (base.isNotBlank()) withContext(io) { vault.delete(customAssistantVaultKey(base)) }
        refresh()
    }

    private fun currentClient(): AssistantModelClient {
        modelOverride?.let { return it }
        val current = settings.value
        return when (current.provider) {
            AssistantProvider.Kelma -> KelmaAssistantClient(
                current.kelmaEndpoint, { kelmaToken }, httpClient, model = current.kelmaModel, effort = current.kelmaEffort,
            )
            AssistantProvider.OpenRouter -> {
                if (openRouterKey == null) {
                    throw AssistantModelException(AssistantModelException.Kind.SignInRequired, "Add your OpenRouter key in the assistant settings.")
                }
                requireDeviceConsent(current, "OpenRouter")
                openRouterClient(
                    current.openRouterBaseUrl, current.openRouterModel, { openRouterKey }, httpClient,
                    media = currentMedia().capabilities,
                    effort = requestedEffort(current.openRouterReasoning, current.openRouterEffort),
                    today = today,
                )
            }
            AssistantProvider.Custom -> {
                if (current.customBaseUrl.isBlank()) {
                    throw AssistantModelException(AssistantModelException.Kind.SignInRequired, "Set up your endpoint in the assistant settings.")
                }
                requireDeviceConsent(current, "your endpoint")
                OpenAiCompatibleClient(current.customBaseUrl, current.customModel, { customKey }, httpClient, today = today)
            }
        }
    }

    /** Nothing goes to a third-party service before the learner allowed it on this device. */
    private fun requireDeviceConsent(current: AssistantDeviceSettings, service: String) {
        if (current.consentKey !in current.providerConsents) {
            throw AssistantModelException(AssistantModelException.Kind.ConsentRequired, "Allow sending your requests to $service first.")
        }
    }

    /** The media generator for the chosen provider; its capabilities decide which media tools are offered. */
    private fun currentMedia(): AssistantMediaClient {
        mediaOverride?.let { return it }
        val current = settings.value
        return when (current.provider) {
            AssistantProvider.Kelma -> KelmaMediaClient(current.kelmaEndpoint, { kelmaToken }, httpClient)
            AssistantProvider.OpenRouter -> OpenRouterMediaClient(
                current.openRouterBaseUrl,
                current.openRouterImageModel,
                current.openRouterSpeechModel,
                current.openRouterSpeechVoice,
                { openRouterKey },
                httpClient,
            )
            AssistantProvider.Custom -> NoAssistantMedia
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
                    AssistantProvider.OpenRouter -> current.openRouterBaseUrl.substringAfter("://").substringBefore('/')
                    AssistantProvider.Custom -> current.customBaseUrl.substringAfter("://").substringBefore('/')
                },
                signedInEmail = current.kelmaEmail.takeIf { kelmaToken != null && it.isNotBlank() },
                consentAccepted = when (val key = current.consentKey) {
                    null -> if (current.provider == AssistantProvider.Kelma) {
                        consent ?: previous.consentAccepted.takeIf { kelmaToken != null && previous.provider == AssistantProvider.Kelma }
                    } else {
                        null
                    }
                    else -> key in current.providerConsents
                },
                customKeySaved = customKey != null,
                openRouterKeySaved = openRouterKey != null,
                chatModel = when (current.provider) {
                    AssistantProvider.Kelma -> ""
                    AssistantProvider.OpenRouter -> current.openRouterModel
                    AssistantProvider.Custom -> current.customModel
                },
                media = currentMedia().capabilities,
                imageModel = current.openRouterImageModel.takeIf { current.provider == AssistantProvider.OpenRouter }.orEmpty(),
                speechModel = current.openRouterSpeechModel.takeIf { current.provider == AssistantProvider.OpenRouter }.orEmpty(),
                modelLabel = when (current.provider) {
                    AssistantProvider.Kelma -> current.kelmaModel.takeIf(String::isNotBlank)?.let(::assistantModelLabel) ?: AutomaticModelLabel
                    AssistantProvider.OpenRouter -> assistantModelLabel(current.openRouterModel)
                    AssistantProvider.Custom -> current.customModel
                },
                effort = when (current.provider) {
                    AssistantProvider.Kelma -> current.kelmaEffort
                    AssistantProvider.OpenRouter -> current.openRouterEffort
                    AssistantProvider.Custom -> ""
                },
            )
        }
    }

    private suspend fun save(next: AssistantDeviceSettings) {
        withContext(io) { storage.saveAssistantSettings(next) }
        mutableSettings.value = next
    }

    private suspend fun <T> attemptResult(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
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
