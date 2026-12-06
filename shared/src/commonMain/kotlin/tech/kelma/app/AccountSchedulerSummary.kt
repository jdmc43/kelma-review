package tech.kelma.app

import kotlin.math.roundToInt

/**
 * Options › Account settings in plain words: which scheduler and settings the account uses (every Kelma app
 * follows them), whether this device differs, and what is still on its way. Status lines appear only when
 * there is something to say.
 */
internal data class AccountSchedulerSummary(
    val account: String,
    val device: String?,
    val status: List<String>,
    /** This device schedules differently from the account, so "Use my account's settings here" changes something. */
    val deviceDiffers: Boolean,
)

/**
 * Why one would pick each choice, shown under the buttons like every option's explanation. The scheduler itself
 * follows the account at each sync (SchedulerProfilePersistence.observeCloud).
 */
internal val AccountSettingsGuide = OptionGuide(
    "accountSettings",
    "Try a change on this device first; your other apps keep your account's settings until you use it for " +
        "your account. A different scheduler (FSRS-6 or FSRS-7) lasts only until the next sync.",
)

internal fun SchedulerProfileState.summary(signedIn: Boolean): AccountSchedulerSummary {
    val cloudSettings = cloud?.let { runCatching { it.asSettings() }.getOrNull() }
    val deviceDiffers = cloudSettings != null && !local.settings.schedulesLike(cloudSettings)
    val account = when {
        !signedIn -> "These settings stay on this device. Sign in to use them in all your Kelma apps."
        cloud == null || cloudSettings == null -> "Your account's settings arrive with the next sync."
        else ->
            "Your account schedules with ${cloud.plainWords(cloudSettings)}. All your Kelma apps follow these settings."
    }
    val device = when {
        !signedIn -> "This device uses ${local.settings.plainWords()}."
        cloudSettings == null -> null
        deviceDiffers -> "This device uses different settings: ${local.settings.plainWords()}."
        else -> "This device uses your account's settings."
    }
    val updating = projections.pending + projections.running
    val status = listOfNotNull(
        when (syncStatus) {
            SchedulerProfileSyncStatus.Current -> null
            SchedulerProfileSyncStatus.Pending -> "Your change goes to your account at the next sync."
            SchedulerProfileSyncStatus.AwaitingConfirmation ->
                "Your account has your change; the next sync confirms it."
            SchedulerProfileSyncStatus.Conflict ->
                "Another app changed your account's settings at the same time. Sync to choose which to keep."
        },
        ("The server is still updating due dates for ${groupedCount(updating.toInt())} " +
            "${if (updating == 1L) "card" else "cards"}.").takeIf { updating > 0 },
    )
    return AccountSchedulerSummary(account, device, status, deviceDiffers)
}

/** "FSRS-7 (parameters optimized for your reviews, desired retention 90%)". */
internal fun SchedulerProfileSettings.plainWords(): String {
    val extras = buildList {
        val defaults = SchedulerProfileSettings()
        if (maximumInterval != defaults.maximumInterval) add("maximum interval $maximumInterval days")
        if (learningStepsSeconds != defaults.learningStepsSeconds) {
            add("learning steps ${formatSecondSteps(learningStepsSeconds)}")
        }
        if (relearningStepsSeconds != defaults.relearningStepsSeconds) {
            add("relearning steps ${formatSecondSteps(relearningStepsSeconds)}")
        }
    }
    val details = listOf(parameterWords()) + extras + "desired retention ${formatPercent(desiredRetention)}"
    return "${algorithm.label} (${details.joinToString(", ")})"
}

/** A server-only model (RWKV) names itself and the FSRS settings apps use until its dates arrive. */
private fun CloudSchedulerProfile.plainWords(settings: SchedulerProfileSettings): String = if (usesServerDates) {
    val model = schedulerAlgorithmLabel(effectiveAccountAlgorithm, fallback = "")
    "$model, and with ${settings.plainWords()} until its dates arrive"
} else {
    settings.plainWords()
}

/** Whether both settings schedule cards the same way (where they came from doesn't matter). */
internal fun SchedulerProfileSettings.schedulesLike(other: SchedulerProfileSettings): Boolean =
    algorithm == other.algorithm && activeParameters() == other.activeParameters() &&
        desiredRetention == other.desiredRetention && maximumInterval == other.maximumInterval &&
        learningStepsSeconds == other.learningStepsSeconds && relearningStepsSeconds == other.relearningStepsSeconds

private fun SchedulerProfileSettings.activeParameters(): List<Double> =
    if (algorithm == SchedulerAlgorithm.Fsrs7) fsrs7?.parameters ?: DefaultFsrs7Parameters else parameters

private fun SchedulerProfileSettings.parameterWords(): String {
    val fsrs7 = algorithm == SchedulerAlgorithm.Fsrs7
    val source = if (fsrs7) this.fsrs7?.parameterSource ?: SchedulerProfileSource.Default else parameterSource
    return when {
        activeParameters() == (if (fsrs7) DefaultFsrs7Parameters else DefaultFsrs6Parameters) -> "default parameters"
        source == SchedulerProfileSource.ClientOptimized || source == SchedulerProfileSource.ServerOptimized ->
            "parameters optimized for your reviews"
        else -> "parameters you set"
    }
}

private fun formatSecondSteps(seconds: List<Int>): String =
    if (seconds.isEmpty()) "none" else formatMinuteSteps(seconds.map { (it / 60).coerceAtLeast(1) })

private fun formatPercent(value: Double): String {
    val tenths = (value * 1000).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10}%" else "${tenths / 10}.${tenths % 10}%"
}

/** The two ways to use scheduler settings, worded the same wherever they appear (account settings, optimizer). */
internal const val TryOnThisDeviceLabel = "Try on this device only"
internal const val UseForMyAccountLabel = "Use for my account (all apps)"
internal const val TriedOnThisDeviceMessage = "This device now uses these settings."
internal const val UsedForMyAccountMessage = "Saved for your account. Your other apps follow at their next sync."
