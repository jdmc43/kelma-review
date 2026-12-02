package tech.kelma.app

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The KelmaSync limit for one RWKV model package upload. */
internal const val MaxRwkvPackageBytes = 48 * 1024 * 1024

internal const val RwkvLicenseNotice =
    "You supply these weights and are responsible for their license. Kelma ships no RWKV weights."

/** Weights metadata of the account's RWKV model. KelmaSync never sends the weights back. */
@Serializable
data class RwkvWeightsInfo(
    val format: String = "",
    @SerialName("weights_sha256") val weightsSha256: String = "",
    @SerialName("model_label") val modelLabel: String = "",
    val architecture: String = "",
    @SerialName("parameter_count") val parameterCount: Long = 0,
    @SerialName("size_bytes") val sizeBytes: Long = 0,
    @SerialName("created_at") val createdAt: String = "",
    /** tiny | small | big; empty from servers before the Big model. */
    @SerialName("size_class") val sizeClass: String = "",
    @SerialName("state_bytes_per_card") val stateBytesPerCard: Long = 0,
) {
    /** "Big model · 2.76M parameters · ~25 KB per reviewed card", or "" from older servers. */
    val sizeLine: String
        get() {
            val name = when (sizeClass) {
                "tiny" -> "Tiny"
                "small" -> "Small"
                "big" -> "Big"
                "" -> return ""
                else -> sizeClass
            }
            val parts = mutableListOf("$name model")
            if (parameterCount > 0) parts += "${(parameterCount / 10_000) / 100.0}M parameters"
            if (stateBytesPerCard > 0) parts += "~${(stateBytesPerCard + 512) / 1024} KB per reviewed card"
            return parts.joinToString(" · ")
        }
}

/** How the server offers the Big model (paid-only on Kelma's hosted KelmaSync). */
@Serializable
data class RwkvBigInfo(
    val policy: String = "",
    /** Kelma billing applies: show the Plans link. */
    val billing: Boolean = false,
    @SerialName("plans_url") val plansUrl: String = "",
    val entitled: Boolean = false,
)

/** `GET /v2/rwkv`: the account's RWKV weights, engine state and replay progress. */
@Serializable
data class RwkvModelStatus(
    val weights: RwkvWeightsInfo? = null,
    val state: String = "no_weights",
    @SerialName("replay_done") val replayDone: Long = 0,
    @SerialName("replay_total") val replayTotal: Long = 0,
    @SerialName("last_error") val lastError: String = "",
    @SerialName("active_algorithm") val activeAlgorithm: String = "fsrs-6",
    @SerialName("fallback_algorithm") val fallbackAlgorithm: String = "",
    @SerialName("license_notice") val licenseNotice: String = RwkvLicenseNotice,
    /** A stored Big model that is not running, and why (plan_required, ...). */
    @SerialName("suspended_weights") val suspendedWeights: RwkvWeightsInfo? = null,
    @SerialName("suspended_reason") val suspendedReason: String = "",
    val notice: String = "",
    val big: RwkvBigInfo = RwkvBigInfo(),
) {
    /** One sentence about the Big model on this server, or "" (Big for everyone). */
    val bigNote: String
        get() = when {
            big.policy == "off" -> "This server runs the Small and Tiny models; Big is not offered."
            big.policy == "paid" && big.billing ->
                "The Big model (about 0.3% more accurate than Small, ~8x the compute) needs a paid plan. " +
                    "Small and Tiny work on every plan."
            big.policy == "paid" -> "This server can't verify plans, so it does not run the Big model. Small and Tiny work."
            else -> ""
        }

    /** The Plans page, when Kelma billing applies and Big isn't available to this account yet. */
    val plansUrl: String?
        get() = big.plansUrl.takeIf { big.billing && !big.entitled && it.startsWith("https://") }

    val engineState: RwkvEngineState get() = RwkvEngineState.fromWire(state)
    val usesRwkv: Boolean get() = activeAlgorithm == "rwkv"

    /** Replay progress in 0..1, or null when no replay is running. */
    val replayProgress: Float?
        get() = if (engineState == RwkvEngineState.Replaying && replayTotal > 0) {
            (replayDone.toFloat() / replayTotal.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }

    /** One line for the account's active scheduler, shown on every signed-in surface. */
    val activeSchedulerLabel: String
        get() = schedulerAlgorithmLabel(activeAlgorithm, fallbackAlgorithm)

    val stateLabel: String
        get() = when (engineState) {
            RwkvEngineState.NoWeights -> "No model uploaded"
            RwkvEngineState.Pending -> "Waiting to replay your history"
            RwkvEngineState.Replaying -> "Replaying your history ($replayDone of $replayTotal reviews)"
            RwkvEngineState.Ready -> "Ready"
            RwkvEngineState.Failed -> "Replay failed" + lastError.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
            RwkvEngineState.Paused -> when (state) {
                "plan_required" -> "Big model paused: it needs a paid plan"
                "big_disabled" -> "Big model paused: this server runs Small and Tiny models only"
                else -> "Big model paused: your collection is above this server's Big limit"
            }
        }
}

enum class RwkvEngineState {
    NoWeights,
    Pending,
    Replaying,
    Ready,
    Failed,
    /** Only a Big model is stored and it may not run now (plan, server policy, limits). */
    Paused,
    ;

    companion object {
        fun fromWire(value: String): RwkvEngineState = when (value) {
            "pending" -> Pending
            "replaying" -> Replaying
            "ready" -> Ready
            "failed" -> Failed
            "plan_required", "big_disabled", "account_too_large" -> Paused
            else -> NoWeights
        }
    }
}

/** Human label of a profile algorithm, e.g. "RWKV (FSRS-6 between syncs)". */
internal fun schedulerAlgorithmLabel(algorithm: String, fallback: String): String {
    fun name(value: String) = when (value) {
        "fsrs-6" -> "FSRS-6"
        "fsrs-7" -> "FSRS-7"
        "rwkv" -> "RWKV"
        else -> value.uppercase()
    }
    return if (algorithm == "rwkv" && fallback.isNotBlank()) {
        "RWKV (${name(fallback)} between syncs)"
    } else {
        name(algorithm.ifBlank { "fsrs-6" })
    }
}

/** True when the picked file looks like a model package KelmaSync accepts. */
internal fun isRwkvPackageFilename(filename: String): Boolean =
    filename.substringAfterLast('.', "").lowercase() == "zip"

/** How long the Options screen waits before refreshing the RWKV status. */
internal fun rwkvStatusPollDelayMillis(status: RwkvModelStatus?): Long = when (status?.engineState) {
    RwkvEngineState.Pending, RwkvEngineState.Replaying -> 2_000L
    else -> 30_000L
}

/** Account actions behind the Options "RWKV model" section. */
data class RwkvModelActions(
    val loadStatus: suspend () -> RwkvModelStatus,
    /** Opens the platform picker and uploads; null when the user cancels. */
    val pickAndUpload: suspend (licenseAcknowledged: Boolean) -> RwkvModelStatus?,
    val delete: suspend () -> RwkvModelStatus,
    val setRwkvScheduling: suspend (useRwkv: Boolean) -> Unit,
)
