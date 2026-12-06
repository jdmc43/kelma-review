package tech.kelma.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** The answer to "How do you want to start?" (`onboarding.start`). */
enum class StartChoice(val key: String) {
    Anki("anki"),
    Immersion("immersion"),
    New("new"),
    Skipped("skipped"),
    ;

    /** Anki users know presets, steps and FSRS; everyone else starts with the basic options. */
    val showsAdvancedOptions: Boolean get() = this == Anki

    companion object {
        fun of(key: String?): StartChoice? = entries.firstOrNull { it.key == key }
    }
}

/** The guided first review's steps, in order (`tour.<key>`). */
enum class TourStep(val key: String) {
    Reveal("reveal"),
    Rate("rate"),
    Due("due"),
    Undo("undo"),
    Assistant("assistant"),
}

/**
 * The preference keys onboarding uses, shared with kelma.tech and Kelma Immersion through KelmaSync (its
 * API.md lists them). An absent `options.advanced` shows the advanced options, as before onboarding existed.
 */
internal object OnboardingKeys {
    const val Start = "onboarding.start"
    const val Advanced = "options.advanced"
    const val TourOn = "tour.on"

    fun tourStep(step: TourStep): String = "tour.${step.key}"

    fun tip(tip: Tip): String = "tips.${tip.key}"
}

/** What the open collection's preferences say about onboarding. */
data class OnboardingState(val preferences: AccountPreferences = AccountPreferences()) {
    val start: StartChoice? get() = StartChoice.of(preferences.string(OnboardingKeys.Start))
    val showAdvancedOptions: Boolean get() = preferences.boolean(OnboardingKeys.Advanced) ?: true
    val tourOn: Boolean get() = preferences.boolean(OnboardingKeys.TourOn) == true
    val tourDone: Set<TourStep>
        get() = TourStep.entries.filterTo(mutableSetOf()) { preferences.boolean(OnboardingKeys.tourStep(it)) == true }

    /** The step the guided review is at, or null when it isn't running or is finished. */
    val tourStep: TourStep? get() = if (tourOn) TourStep.entries.firstOrNull { it !in tourDone } else null

    fun tipSeen(tip: Tip): Boolean = preferences.boolean(OnboardingKeys.tip(tip)) == true
}

/**
 * Onboarding for the open collection: holds its preferences and records the learner's progress. Changes show
 * at once and are written in order; [reload] reads them back after a sync or when another collection opens.
 * [onChanged] runs after each write, so the app can share it with the account's other clients.
 */
@Stable
internal class OnboardingHost(
    private val scope: CoroutineScope,
    private val load: suspend () -> AccountPreferences,
    private val save: suspend (Map<String, JsonElement>) -> Unit,
    private val onChanged: () -> Unit = {},
    private val onFailure: (Exception) -> Unit = { throw it },
    private val clock: () -> Long = ::currentEpochMillis,
) {
    private val writes = Mutex()
    var state by mutableStateOf(OnboardingState())
        private set

    /** The open collection's preferences have been read (tips wait for this, so a seen one never flashes). */
    var loaded by mutableStateOf(false)
        private set

    /** Reads the collection's preferences again, after the writes already made (a sync or another collection). */
    suspend fun reload() {
        writes.withLock {
            state = OnboardingState(load())
            loaded = true
        }
    }

    /** Records the answer; its Options default applies only while the learner hasn't chosen Basic or Advanced. */
    fun chooseStart(choice: StartChoice) {
        val values = mutableMapOf<String, JsonElement>(OnboardingKeys.Start to JsonPrimitive(choice.key))
        if (state.preferences.boolean(OnboardingKeys.Advanced) == null) {
            values[OnboardingKeys.Advanced] = JsonPrimitive(choice.showsAdvancedOptions)
        }
        if (choice == StartChoice.New) values += tourRestart()
        write(values)
    }

    fun setShowAdvancedOptions(show: Boolean) = write(mapOf(OnboardingKeys.Advanced to JsonPrimitive(show)))

    fun markTipSeen(tip: Tip) {
        if (!state.tipSeen(tip)) write(mapOf(OnboardingKeys.tip(tip) to JsonPrimitive(true)))
    }

    /** Every tip shows again, once, the next time its feature appears. */
    fun resetTips() = write(Tip.entries.associate { OnboardingKeys.tip(it) to JsonPrimitive(false) })

    fun completeTourStep(step: TourStep) {
        if (step in state.tourDone) return
        val finished = TourStep.entries.all { it == step || it in state.tourDone }
        write(
            buildMap {
                put(OnboardingKeys.tourStep(step), JsonPrimitive(true))
                if (finished) put(OnboardingKeys.TourOn, JsonPrimitive(false))
            },
        )
    }

    fun skipTour() = write(mapOf(OnboardingKeys.TourOn to JsonPrimitive(false)))

    /** Starts the guided review from its first step; it runs in the next review. */
    fun restartTour() = write(tourRestart())

    /** Starts the guided review only if this collection never ran it (the starter deck from an empty deck list). */
    fun startTourIfNew() {
        val untouched = state.preferences.entries.keys.none { it == OnboardingKeys.TourOn || it.startsWith("tour.") }
        if (untouched) restartTour()
    }

    /** Copies the device's first-run answer into an account that has none (it was asked before sign-in). */
    fun adoptStart(choice: StartChoice) {
        if (state.start != null) return
        val values = mutableMapOf<String, JsonElement>(OnboardingKeys.Start to JsonPrimitive(choice.key))
        if (state.preferences.boolean(OnboardingKeys.Advanced) == null) {
            values[OnboardingKeys.Advanced] = JsonPrimitive(choice.showsAdvancedOptions)
        }
        write(values)
    }

    private fun tourRestart(): Map<String, JsonElement> =
        TourStep.entries.associate { OnboardingKeys.tourStep(it) to JsonPrimitive(false) } +
            (OnboardingKeys.TourOn to JsonPrimitive(true))

    private fun write(values: Map<String, JsonElement>) {
        state = OnboardingState(state.preferences.set(values, clock()))
        scope.launch {
            try {
                writes.withLock { save(values) }
                onChanged()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                onFailure(failure)
            }
        }
    }
}

/** Provided by the app; screens read onboarding state and record progress through it (null in isolated tests). */
internal val LocalOnboarding = staticCompositionLocalOf<OnboardingHost?> { null }
