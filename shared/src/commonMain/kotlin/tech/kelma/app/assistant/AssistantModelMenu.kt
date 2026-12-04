package tech.kelma.app.assistant

import kotlinx.serialization.Serializable

/** How a model reasons: the efforts it accepts (strongest first) and the one it uses by default (blank: unknown). */
@Serializable
internal data class AssistantReasoning(val efforts: List<String>, val defaultEffort: String = "")

/**
 * One entry of the model menu in the chat header, the same for every provider. [id] is what the provider is
 * sent: an id from Kelma's menu, an OpenRouter model id, or a custom endpoint's model name.
 */
internal data class AssistantModelOption(
    val id: String,
    val name: String,
    /** The model's maker, for example "Google". */
    val provider: String = "",
    /** What it is good for (Kelma), or its price (OpenRouter). */
    val detail: String = "",
    /** free, low, medium or high: how quickly it uses credit (Kelma). */
    val priceTier: String? = null,
    /** Who pays, for Kelma accounts that also have personal keys: "Included Usage" or the key's name. */
    val billing: String? = null,
    val ownKey: Boolean = false,
    /** False when the account's plan doesn't cover it (Kelma's Included Usage on the free plan). */
    val allowed: Boolean = true,
    /** What the provider uses when nothing is chosen (Kelma: the account's kelma.tech choice). */
    val isDefault: Boolean = false,
    val reasoning: AssistantReasoning? = null,
)

/** The header's name for a chosen model id: without its credential and maker ("gemini-3.1-flash-lite"). */
internal fun assistantModelLabel(id: String): String = id.substringAfter("::").substringAfterLast('/').ifBlank { id }

/** Kelma's blank choice: the model the account chose on kelma.tech. */
internal const val AutomaticModelLabel = "Automatic"

/** OpenRouter's unified reasoning efforts, strongest first, as the model menu names them. */
internal val ReasoningEffortLabels = linkedMapOf(
    "max" to "Max",
    "xhigh" to "Extra high",
    "high" to "High",
    "medium" to "Medium",
    "low" to "Low",
    "minimal" to "Minimal",
    "none" to "Off",
)

internal fun reasoningEffortLabel(effort: String): String = ReasoningEffortLabels[effort] ?: effort

/** The efforts OpenRouter lists for a model ([parameters] and its `reasoning` metadata), as the server reads them. */
internal fun openRouterReasoning(
    parameters: List<String>?,
    supportedEfforts: List<String>?,
    defaultEffort: String?,
    mandatory: Boolean,
    defaultEnabled: Boolean?,
): AssistantReasoning? {
    if (parameters?.contains("reasoning") != true) return null
    val listed = supportedEfforts ?: listOf("high", "medium", "low", "none")
    val efforts = ReasoningEffortLabels.keys.filter { it in listed && !(mandatory && it == "none") }
    if (efforts.isEmpty()) return null
    val default = when {
        defaultEnabled == false && "none" in efforts -> "none"
        defaultEffort in efforts -> defaultEffort.orEmpty()
        else -> ""
    }
    return AssistantReasoning(efforts, default)
}

/**
 * The effort to request: the learner's choice if the model takes it, else the model's own default, sent
 * explicitly (same thinking budget, but providers such as Gemini then share their thoughts). Null: send nothing.
 */
internal fun requestedEffort(reasoning: AssistantReasoning?, chosen: String): String? {
    if (reasoning == null) return null
    return chosen.takeIf { it in reasoning.efforts } ?: reasoning.defaultEffort.ifBlank { null }
}

/** Case-insensitive search over names, ids and makers; every word must match. */
internal fun List<AssistantModelOption>.matching(query: String): List<AssistantModelOption> =
    filter { option -> matchesWords(query, option.name, option.id, option.provider, option.billing.orEmpty()) }

internal fun matchesWords(query: String, vararg fields: String): Boolean {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter(String::isNotEmpty)
    val haystack = fields.joinToString(" ").lowercase()
    return words.all { it in haystack }
}

/** "Google: Gemini 3.1 Flash Lite" → maker "Google" and name "Gemini 3.1 Flash Lite". */
internal fun splitModelName(name: String, id: String): Pair<String, String> {
    val colon = name.indexOf(": ")
    return if (colon > 0) {
        name.take(colon) to name.substring(colon + 2)
    } else {
        id.substringBefore('/', missingDelimiterValue = "") to name.ifBlank { id }
    }
}
