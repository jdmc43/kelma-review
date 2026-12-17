package tech.kelma.app

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import tech.kelma.fsrs.Scheduler
import tech.kelma.fsrs.SchedulerConfig
import tech.kelma.fsrs.validateParameters7
import kotlin.time.Duration.Companion.seconds

@Serializable
enum class SchedulerProfileSource {
    @SerialName("default")
    Default,

    @SerialName("client_optimized")
    ClientOptimized,

    @SerialName("manual")
    Manual,

    /** FSRS-7 parameters optimized by KelmaSync's fsrs-rs optimizer. */
    @SerialName("server_optimized")
    ServerOptimized,
}

/** FSRS-7 parameters and their provenance; kept beside the FSRS-6 set so switching back loses nothing. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Fsrs7ProfileSettings(
    // Always sent: KelmaSync requires both, and Json here omits defaults.
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val parameters: List<Double> = DefaultFsrs7Parameters,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    @SerialName("parameter_source")
    val parameterSource: SchedulerProfileSource = SchedulerProfileSource.Default,
    val optimizer: String = "",
    @SerialName("optimizer_version") val optimizerVersion: String = "",
    @SerialName("optimization_history_hash") val optimizationHistoryHash: String = "",
    @SerialName("optimization_through_review_id") val optimizationThroughReviewId: Long? = null,
    @SerialName("quality_metrics") val qualityMetrics: JsonObject = JsonObject(emptyMap()),
) {
    fun validated(): Fsrs7ProfileSettings {
        validateParameters7(parameters)
        if (parameterSource == SchedulerProfileSource.ServerOptimized ||
            parameterSource == SchedulerProfileSource.ClientOptimized
        ) {
            require(
                optimizer.isNotBlank() && optimizerVersion.isNotBlank() &&
                    optimizationHistoryHash.isNotBlank() && optimizationThroughReviewId != null,
            ) { "Optimized FSRS-7 parameters require optimizer and history provenance" }
        }
        return this
    }
}

@Serializable
data class SchedulerProfileSettings(
    val algorithm: SchedulerAlgorithm = SchedulerAlgorithm.Fsrs6,
    val parameters: List<Double> = DefaultFsrs6Parameters,
    val parameterSource: SchedulerProfileSource = SchedulerProfileSource.Default,
    val desiredRetention: Double = 0.90,
    val retentionSource: SchedulerProfileSource = SchedulerProfileSource.Default,
    val maximumInterval: Int = 36_500,
    val learningStepsSeconds: List<Int> = listOf(60, 600),
    val relearningStepsSeconds: List<Int> = listOf(600),
    val enableShortTerm: Boolean = true,
    val enableFuzzing: Boolean = false,
    /** "Wait longer after repeated Agains" (FSRS-7's policy v5). */
    val enableSpacedRetries: Boolean = false,
    val optimizer: String = "",
    val optimizerVersion: String = "",
    val optimizationHistoryHash: String = "",
    val optimizationThroughReviewId: Long? = null,
    val qualityMetrics: JsonObject = JsonObject(emptyMap()),
    /** FSRS-7 parameter set; required when [algorithm] is FSRS-7, kept otherwise. */
    val fsrs7: Fsrs7ProfileSettings? = null,
    /**
     * When this profile's run of FSRS-7 began (policy v2); set by
     * [SchedulerProfilePersistence.applyLocal] or taken from KelmaSync, never a user setting.
     */
    val fsrs7SwitchedAtMillis: Long? = null,
    /**
     * When this profile's run of "Spread out due dates" ([enableFuzzing], FSRS-7's policy v4) began; set by
     * [SchedulerProfilePersistence.applyLocal] or taken from KelmaSync, never a user setting.
     */
    val fuzzingSinceMillis: Long? = null,
    /** When this profile's run of [enableSpacedRetries] began, like [fuzzingSinceMillis]. */
    val spacedRetriesSinceMillis: Long? = null,
) {
    fun validated(forCloud: Boolean = false): SchedulerProfileSettings {
        require(algorithm == SchedulerAlgorithm.Fsrs6 || algorithm == SchedulerAlgorithm.Fsrs7) {
            "Account scheduler profiles use FSRS-6 or FSRS-7"
        }
        require(algorithm != SchedulerAlgorithm.Fsrs7 || fsrs7 != null) { "FSRS-7 needs its parameters" }
        fsrs7?.validated()
        require(desiredRetention in 0.70..0.99) {
            "Desired retention must be between 70% and 99%"
        }
        require(enableShortTerm) { "Short-term scheduling must be enabled" }
        require(!enableFuzzing || algorithm == SchedulerAlgorithm.Fsrs7) { "Spreading due dates needs FSRS-7" }
        require(!enableSpacedRetries || algorithm == SchedulerAlgorithm.Fsrs7) { "Spaced retries need FSRS-7" }
        Scheduler(
            SchedulerConfig(
                parameters = parameters,
                desiredRetention = desiredRetention,
                learningSteps = learningStepsSeconds.map { it.seconds },
                relearningSteps = relearningStepsSeconds.map { it.seconds },
                maximumIntervalDays = maximumInterval,
                enableShortTerm = enableShortTerm,
                enableFuzzing = false, // FSRS-6 never fuzzes; FSRS-7's spread is policy v4's
            ),
        )
        if (forCloud && (
                parameterSource == SchedulerProfileSource.ClientOptimized ||
                    retentionSource == SchedulerProfileSource.ClientOptimized
            )
        ) {
            require(
                optimizer.isNotBlank() && optimizerVersion.isNotBlank() &&
                    optimizationHistoryHash.length == 64 && optimizationThroughReviewId != null,
            ) { "Optimized profiles require optimizer and history provenance" }
        }
        return this
    }

    fun asDeckOptions(): DeckOptions = DeckOptions(
        desiredRetention = desiredRetention,
        fsrsParameters = parameters,
        schedulerAlgorithm = algorithm,
        fsrs7Parameters = fsrs7?.parameters ?: DefaultFsrs7Parameters,
        maximumIntervalDays = maximumInterval,
        fsrsLearningStepsSeconds = learningStepsSeconds,
        fsrsRelearningStepsSeconds = relearningStepsSeconds,
    ).validated()

    companion object {
        /**
         * A new collection's profile: FSRS-7 with its default parameters (the FSRS-6 set kept beside them), due
         * dates spread.
         */
        val NewCollection = SchedulerProfileSettings(
            algorithm = SchedulerAlgorithm.Fsrs7,
            fsrs7 = Fsrs7ProfileSettings(),
            enableFuzzing = true,
            enableSpacedRetries = true,
        )

        fun fromDeckOptions(
            options: DeckOptions,
            parameterSource: SchedulerProfileSource = SchedulerProfileSource.Manual,
            retentionSource: SchedulerProfileSource = SchedulerProfileSource.Manual,
            fsrs7: Fsrs7ProfileSettings? = null,
        ): SchedulerProfileSettings {
            val validated = options.validated()
            require(validated.effectiveSchedulerAlgorithm != SchedulerAlgorithm.Fsrs5) {
                "Legacy FSRS-5 settings cannot be published as FSRS-6"
            }
            val fsrs7Settings = fsrs7?.takeIf { it.parameters == validated.fsrs7Parameters }
                ?: Fsrs7ProfileSettings(
                    parameters = validated.fsrs7Parameters,
                    parameterSource = if (validated.fsrs7Parameters == DefaultFsrs7Parameters) {
                        SchedulerProfileSource.Default
                    } else {
                        SchedulerProfileSource.Manual
                    },
                ).takeIf { validated.effectiveSchedulerAlgorithm == SchedulerAlgorithm.Fsrs7 || fsrs7 != null }
            return SchedulerProfileSettings(
                algorithm = validated.effectiveSchedulerAlgorithm,
                fsrs7 = fsrs7Settings,
                parameters = validated.fsrsParameters,
                parameterSource = parameterSource,
                desiredRetention = validated.desiredRetention,
                retentionSource = retentionSource,
                maximumInterval = validated.maximumIntervalDays,
                learningStepsSeconds = validated.effectiveLearningStepsSeconds,
                relearningStepsSeconds = validated.effectiveRelearningStepsSeconds,
            ).validated()
        }
    }
}

@Serializable
data class CloudSchedulerProfile(
    val version: Long = 0,
    val algorithm: String = "fsrs-6",
    @SerialName("scheduler_implementation") val schedulerImplementation: String = "kelma-go-fsrs",
    @SerialName("scheduler_version") val schedulerVersion: String = "",
    @SerialName("idempotency_key") val idempotencyKey: String = "",
    val parameters: List<Double> = DefaultFsrs6Parameters,
    @SerialName("parameter_source") val parameterSource: SchedulerProfileSource = SchedulerProfileSource.Default,
    @SerialName("desired_retention") val desiredRetention: Double = 0.90,
    @SerialName("retention_source") val retentionSource: SchedulerProfileSource = SchedulerProfileSource.Default,
    @SerialName("maximum_interval") val maximumInterval: Int = 36_500,
    @SerialName("learning_steps_seconds") val learningStepsSeconds: List<Int> = listOf(60, 600),
    @SerialName("relearning_steps_seconds") val relearningStepsSeconds: List<Int> = listOf(600),
    @SerialName("enable_short_term") val enableShortTerm: Boolean = true,
    @SerialName("enable_fuzzing") val enableFuzzing: Boolean = false,
    @SerialName("enable_spaced_retries") val enableSpacedRetries: Boolean = false,
    @SerialName("config_hash") val configHash: String = "",
    val optimizer: String = "",
    @SerialName("optimizer_version") val optimizerVersion: String = "",
    @SerialName("optimization_history_hash") val optimizationHistoryHash: String = "",
    @SerialName("optimization_through_review_id") val optimizationThroughReviewId: Long? = null,
    @SerialName("quality_metrics") val qualityMetrics: JsonObject = JsonObject(emptyMap()),
    @SerialName("created_at") val createdAt: String = "",
    val fsrs7: Fsrs7ProfileSettings? = null,
    /** When the account switched to FSRS-7 (kelma-fsrs7-policy v2); set while it schedules with FSRS-7. */
    @SerialName("fsrs7_switched_at_ms") val fsrs7SwitchedAtMillis: Long? = null,
    /** When the account turned "Spread out due dates" on (kelma-fsrs7-policy v4); set while it is on. */
    @SerialName("fuzzing_since_ms") val fuzzingSinceMillis: Long? = null,
    /** When the account turned "Wait longer after repeated Agains" on (kelma-fsrs7-policy v5); set while it is on. */
    @SerialName("spaced_retries_since_ms") val spacedRetriesSinceMillis: Long? = null,
    /** Set by KelmaSync when it shows this client a different algorithm than the account's (e.g. RWKV). */
    @SerialName("account_algorithm") val accountAlgorithm: String = "",
) {
    /** The account's real algorithm name. */
    val effectiveAccountAlgorithm: String
        get() = accountAlgorithm.ifBlank { algorithm }

    fun asSettings(): SchedulerProfileSettings {
        val local = requireNotNull(SchedulerAlgorithm.fromProfileName(algorithm)) {
            "KelmaSync returned an unsupported scheduler algorithm"
        }
        return SchedulerProfileSettings(
            algorithm = local,
            fsrs7 = fsrs7,
            parameters = parameters,
            parameterSource = parameterSource,
            desiredRetention = desiredRetention,
            retentionSource = retentionSource,
            maximumInterval = maximumInterval,
            learningStepsSeconds = learningStepsSeconds,
            relearningStepsSeconds = relearningStepsSeconds,
            enableShortTerm = enableShortTerm,
            enableFuzzing = enableFuzzing,
            enableSpacedRetries = enableSpacedRetries,
            optimizer = optimizer,
            optimizerVersion = optimizerVersion,
            optimizationHistoryHash = optimizationHistoryHash,
            optimizationThroughReviewId = optimizationThroughReviewId,
            qualityMetrics = qualityMetrics,
            fsrs7SwitchedAtMillis = fsrs7SwitchedAtMillis.takeIf { local == SchedulerAlgorithm.Fsrs7 },
            fuzzingSinceMillis = fuzzingSinceMillis.takeIf { local == SchedulerAlgorithm.Fsrs7 && enableFuzzing },
            spacedRetriesSinceMillis = spacedRetriesSinceMillis.takeIf {
                local == SchedulerAlgorithm.Fsrs7 && enableSpacedRetries
            },
        ).validated()
    }
}

/**
 * When the account switched to FSRS-7 (kelma-fsrs7-policy v2): answers given before it can't leave a card in
 * learning. While KelmaSync schedules the account with FSRS-7 its time decides (none from a server without
 * policy v2, so dates match its own); otherwise this device's own switch (signed out, or a switch not yet
 * confirmed). Null unless this device schedules with FSRS-7.
 */
internal fun fsrs7SwitchedAtMillis(local: SchedulerProfileSettings, cloud: CloudSchedulerProfile?): Long? = when {
    local.algorithm != SchedulerAlgorithm.Fsrs7 -> null
    cloud?.algorithm == "fsrs-7" -> cloud.fsrs7SwitchedAtMillis
    else -> local.fsrs7SwitchedAtMillis
}

internal val SchedulerProfileState.fsrs7SwitchedAtMillis: Long?
    get() = fsrs7SwitchedAtMillis(local.settings, cloud)

/**
 * When "Spread out due dates" was turned on (kelma-fsrs7-policy v4): only answers given since are spread. Like the
 * switch time, KelmaSync's decides while it spreads the account's FSRS-7 dates, else this device's own. Null unless
 * this device spreads FSRS-7 due dates.
 */
internal fun fuzzingSinceMillis(local: SchedulerProfileSettings, cloud: CloudSchedulerProfile?): Long? = when {
    local.algorithm != SchedulerAlgorithm.Fsrs7 || !local.enableFuzzing -> null
    cloud?.algorithm == "fsrs-7" && cloud.enableFuzzing -> cloud.fuzzingSinceMillis
    else -> local.fuzzingSinceMillis
}

internal val SchedulerProfileState.fuzzingSinceMillis: Long?
    get() = fuzzingSinceMillis(local.settings, cloud)

/**
 * When "Wait longer after repeated Agains" was turned on (kelma-fsrs7-policy v5): only Agains given since are spaced.
 * Decided like [fuzzingSinceMillis].
 */
internal fun spacedRetriesSinceMillis(local: SchedulerProfileSettings, cloud: CloudSchedulerProfile?): Long? = when {
    local.algorithm != SchedulerAlgorithm.Fsrs7 || !local.enableSpacedRetries -> null
    cloud?.algorithm == "fsrs-7" && cloud.enableSpacedRetries -> cloud.spacedRetriesSinceMillis
    else -> local.spacedRetriesSinceMillis
}

internal val SchedulerProfileState.spacedRetriesSinceMillis: Long?
    get() = spacedRetriesSinceMillis(local.settings, cloud)

/** A KelmaSync FSRS-7 optimization result (`POST /v2/scheduler-profile/fsrs7-optimizations`). */
@Serializable
data class Fsrs7Optimization(
    val run: Fsrs7OptimizationRun = Fsrs7OptimizationRun(),
    val fsrs7: Fsrs7ProfileSettings? = null,
)

@Serializable
data class Fsrs7OptimizationRun(
    val status: String = "",
    @SerialName("review_count") val reviewCount: Long = 0,
    @SerialName("quality_metrics") val qualityMetrics: JsonObject = JsonObject(emptyMap()),
)

/**
 * Algorithms this app schedules, sent to KelmaSync with every scheduler profile request, policy v4's spread of FSRS-7
 * due dates and policy v5's spaced retries (without them, KelmaSync shows those settings off).
 */
internal const val SupportedSchedulerAlgorithms = "fsrs-6,fsrs-7,fsrs-7-fuzz,fsrs-7-retries"
internal const val SchedulerAlgorithmsHeader = "X-Kelma-Scheduler-Algorithms"

@Serializable
data class SchedulerProjectionSummary(
    val pending: Long = 0,
    val running: Long = 0,
    val succeeded: Long = 0,
    val failed: Long = 0,
    val superseded: Long = 0,
    val stale: Long = 0,
)

@Serializable
data class SchedulerProfileResponse(
    val profile: CloudSchedulerProfile = CloudSchedulerProfile(),
    val projections: SchedulerProjectionSummary = SchedulerProjectionSummary(),
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SchedulerProfileCandidate(
    @SerialName("base_profile_version") val baseProfileVersion: Long,
    @SerialName("idempotency_key") val idempotencyKey: String,
    val parameters: List<Double>,
    @SerialName("parameter_source") val parameterSource: SchedulerProfileSource,
    @SerialName("desired_retention") val desiredRetention: Double,
    @SerialName("retention_source") val retentionSource: SchedulerProfileSource,
    @SerialName("maximum_interval") val maximumInterval: Int,
    @SerialName("learning_steps_seconds") val learningStepsSeconds: List<Int>,
    @SerialName("relearning_steps_seconds") val relearningStepsSeconds: List<Int>,
    @SerialName("enable_short_term") val enableShortTerm: Boolean,
    @SerialName("enable_fuzzing") val enableFuzzing: Boolean,
    @SerialName("enable_spaced_retries") val enableSpacedRetries: Boolean = false,
    val optimizer: String = "",
    @SerialName("optimizer_version") val optimizerVersion: String = "",
    @SerialName("optimization_history_hash") val optimizationHistoryHash: String = "",
    @SerialName("optimization_through_review_id") val optimizationThroughReviewId: Long? = null,
    @SerialName("quality_metrics") val qualityMetrics: JsonObject = JsonObject(emptyMap()),
    // Always sent: KelmaSync keeps the account's algorithm when it is omitted.
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val algorithm: String = "fsrs-6",
    val fsrs7: Fsrs7ProfileSettings? = null,
    /** Request option: spread cards the switch makes due soon over this many days (KelmaSync). */
    @SerialName("spread_days") val spreadDays: Int = 0,
)

@Serializable
data class SchedulerProfileConflictResponse(
    val error: String,
    val server: CloudSchedulerProfile,
    val client: SchedulerProfileCandidate,
)

data class LocalSchedulerProfile(
    val version: Long,
    val settings: SchedulerProfileSettings,
    val createdAtMillis: Long,
)

enum class SchedulerProfileSyncStatus {
    Current,
    Pending,
    AwaitingConfirmation,
    Conflict,
}

data class SchedulerProfileState(
    val local: LocalSchedulerProfile = LocalSchedulerProfile(0, SchedulerProfileSettings(), 0),
    val cloud: CloudSchedulerProfile? = null,
    val projections: SchedulerProjectionSummary = SchedulerProjectionSummary(),
    val syncStatus: SchedulerProfileSyncStatus = SchedulerProfileSyncStatus.Current,
    val desiredLocalVersion: Long? = null,
    val desiredCloudBaseVersion: Long? = null,
    val acknowledgedCloudVersion: Long? = null,
)

internal fun SchedulerProfileSettings.toCandidate(
    baseVersion: Long,
    idempotencyKey: String,
    spreadDays: Int = 0,
): SchedulerProfileCandidate = validated(forCloud = true).let { settings ->
    SchedulerProfileCandidate(
        algorithm = checkNotNull(settings.algorithm.profileName),
        fsrs7 = settings.fsrs7,
        spreadDays = spreadDays,
        baseProfileVersion = baseVersion,
        idempotencyKey = idempotencyKey,
        parameters = settings.parameters,
        parameterSource = settings.parameterSource,
        desiredRetention = settings.desiredRetention,
        retentionSource = settings.retentionSource,
        maximumInterval = settings.maximumInterval,
        learningStepsSeconds = settings.learningStepsSeconds,
        relearningStepsSeconds = settings.relearningStepsSeconds,
        enableShortTerm = settings.enableShortTerm,
        enableFuzzing = settings.enableFuzzing,
        enableSpacedRetries = settings.enableSpacedRetries,
        optimizer = settings.optimizer,
        optimizerVersion = settings.optimizerVersion,
        optimizationHistoryHash = settings.optimizationHistoryHash,
        optimizationThroughReviewId = settings.optimizationThroughReviewId,
        qualityMetrics = settings.qualityMetrics,
    )
}
