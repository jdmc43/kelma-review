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
) {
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
        }
}

enum class RwkvEngineState {
    NoWeights,
    Pending,
    Replaying,
    Ready,
    Failed,
    ;

    companion object {
        fun fromWire(value: String): RwkvEngineState = when (value) {
            "pending" -> Pending
            "replaying" -> Replaying
            "ready" -> Ready
            "failed" -> Failed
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
