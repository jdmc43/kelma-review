package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun DesktopOptionsScreen(
    deckNames: List<String>,
    optionsByDeck: Map<String, DeckOptions>,
    syncing: Boolean,
    schedulerProfile: SchedulerProfileState = SchedulerProfileState(),
    studyDayPolicy: AccountStudyDayPolicy = AccountStudyDayPolicy.systemDefault(),
    schedulerOptimizer: SchedulerOptimizerState = SchedulerOptimizerState(),
    deckPresets: DeckPresetState = DeckPresetState(),
    signedIn: Boolean = false,
    initialDeckName: String? = null,
    onDecks: () -> Unit,
    onAdd: () -> Unit,
    onBrowse: () -> Unit,
    onSync: () -> Unit,
    onCommands: () -> Unit = {},
    onNoteTypes: () -> Unit = {},
    onPlugins: (() -> Unit)? = null,
    onSave: suspend (String, DeckOptions) -> String?,
    onApplyAccountProfile: suspend (DeckOptions, Boolean) -> String? = { _, _ -> null },
    schedulerSwitch: SchedulerSwitchActions = SchedulerSwitchActions(),
    onApplyCloudProfile: suspend () -> String? = { null },
    rwkvModel: RwkvModelActions? = null,
    onSaveStudyDayPolicy: suspend (String, Int) -> String? = { _, _ -> null },
    onStartOptimization: () -> Unit = {},
    onCancelOptimization: () -> Unit = {},
    onApplyOptimizerCandidate: suspend (Boolean) -> String? = { null },
    onDiscardOptimizerCandidate: suspend () -> String? = { null },
    onAssignPreset: suspend (String, String?) -> String? = { _, _ -> null },
    onCreatePreset: suspend (String, String, DeckOptions) -> String? = { _, _, _ -> null },
    onClonePreset: suspend (String, String, String) -> String? = { _, _, _ -> null },
    onRenamePreset: suspend (String, String) -> String? = { _, _ -> null },
    onDeletePreset: suspend (String) -> String? = { null },
) {
    var selectedDeck by remember(deckNames, initialDeckName) {
        mutableStateOf(
            initialDeckName?.takeIf { requested -> deckNames.any { it.equals(requested, ignoreCase = true) } }
                ?: deckNames.firstOrNull().orEmpty(),
        )
    }
    Surface(modifier = Modifier.fillMaxSize(), color = KelmaDesktopColors.Background) {
        Column(Modifier.safeContentPadding()) {
            DesktopTopToolbar(
                onDecks = onDecks,
                onAdd = onAdd,
                onBrowse = onBrowse,
                onOptions = {},
                onSync = onSync,
                syncing = syncing,
                activeItem = "Options",
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                Button(onClick = onNoteTypes, modifier = Modifier.testTag("desktop-note-types")) {
                    Text("Note types")
                }
                Button(onClick = onCommands, modifier = Modifier.testTag("desktop-command-palette")) {
                    Text("Commands")
                }
                onPlugins?.let { openPlugins ->
                    Button(onClick = openPlugins, modifier = Modifier.testTag("desktop-plugin-manager")) {
                        Text("Plugins")
                    }
                }
            }
            if (selectedDeck.isBlank()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Create a deck before configuring options", color = KelmaDesktopColors.TextSecondary)
                }
            } else {
                key(selectedDeck, optionsByDeck[selectedDeck], studyDayPolicy) {
                    DeckOptionsEditor(
                        deckNames = deckNames,
                        selectedDeck = selectedDeck,
                        initial = optionsByDeck[selectedDeck] ?: DeckOptions(),
                        syncing = syncing,
                        schedulerProfile = schedulerProfile,
                        studyDayPolicy = studyDayPolicy,
                        schedulerOptimizer = schedulerOptimizer,
                        deckPresets = deckPresets,
                        signedIn = signedIn,
                        onSelectDeck = { selectedDeck = it },
                        onSave = onSave,
                        onApplyAccountProfile = onApplyAccountProfile,
                        schedulerSwitch = schedulerSwitch,
                        onApplyCloudProfile = onApplyCloudProfile,
                        rwkvModel = rwkvModel,
                        onSaveStudyDayPolicy = onSaveStudyDayPolicy,
                        onStartOptimization = onStartOptimization,
                        onCancelOptimization = onCancelOptimization,
                        onApplyOptimizerCandidate = onApplyOptimizerCandidate,
                        onDiscardOptimizerCandidate = onDiscardOptimizerCandidate,
                        onAssignPreset = onAssignPreset,
                        onCreatePreset = onCreatePreset,
                        onClonePreset = onClonePreset,
                        onRenamePreset = onRenamePreset,
                        onDeletePreset = onDeletePreset,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeckOptionsEditor(
    deckNames: List<String>,
    selectedDeck: String,
    initial: DeckOptions,
    syncing: Boolean,
    schedulerProfile: SchedulerProfileState,
    studyDayPolicy: AccountStudyDayPolicy,
    schedulerOptimizer: SchedulerOptimizerState,
    deckPresets: DeckPresetState,
    signedIn: Boolean,
    onSelectDeck: (String) -> Unit,
    onSave: suspend (String, DeckOptions) -> String?,
    onApplyAccountProfile: suspend (DeckOptions, Boolean) -> String?,
    schedulerSwitch: SchedulerSwitchActions,
    onApplyCloudProfile: suspend () -> String?,
    rwkvModel: RwkvModelActions?,
    onSaveStudyDayPolicy: suspend (String, Int) -> String?,
    onStartOptimization: () -> Unit,
    onCancelOptimization: () -> Unit,
    onApplyOptimizerCandidate: suspend (Boolean) -> String?,
    onDiscardOptimizerCandidate: suspend () -> String?,
    onAssignPreset: suspend (String, String?) -> String?,
    onCreatePreset: suspend (String, String, DeckOptions) -> String?,
    onClonePreset: suspend (String, String, String) -> String?,
    onRenamePreset: suspend (String, String) -> String?,
    onDeletePreset: suspend (String) -> String?,
) {
    var newLimit by remember { mutableStateOf(initial.newCardsPerDay.toString()) }
    var reviewLimit by remember { mutableStateOf(initial.maximumReviewsPerDay.toString()) }
    var learningSteps by remember { mutableStateOf(formatMinuteSteps(initial.learningStepsMinutes)) }
    var relearningSteps by remember { mutableStateOf(formatMinuteSteps(initial.relearningStepsMinutes)) }
    var autoplay by remember { mutableStateOf(initial.autoplayAudio) }
    var answerSeconds by remember { mutableStateOf(initial.maximumAnswerSeconds.toString()) }
    var confirmBeforeUndo by remember { mutableStateOf(initial.confirmBeforeUndo) }
    var retention by remember { mutableStateOf((initial.desiredRetention * 100).toString()) }
    var parameters by remember { mutableStateOf(initial.fsrsParameters.joinToString(", ")) }
    var schedulerAlgorithm by remember { mutableStateOf(initial.effectiveSchedulerAlgorithm) }
    var fsrs7Parameters by remember { mutableStateOf(initial.fsrs7Parameters.joinToString(", ")) }
    var maximumInterval by remember { mutableStateOf(initial.maximumIntervalDays.toString()) }
    var newGatherOrder by remember { mutableStateOf(initial.newCardGatherOrder) }
    var newSortOrder by remember { mutableStateOf(initial.newCardSortOrder) }
    var newMixOrder by remember { mutableStateOf(initial.newReviewMixOrder) }
    var interdayMixOrder by remember { mutableStateOf(initial.interdayLearningMixOrder) }
    var reviewSortOrder by remember { mutableStateOf(initial.reviewSortOrder) }
    var buryNewSiblings by remember { mutableStateOf(initial.buryNewSiblings) }
    var buryReviewSiblings by remember { mutableStateOf(initial.buryReviewSiblings) }
    var buryInterdaySiblings by remember { mutableStateOf(initial.buryInterdayLearningSiblings) }
    var usePrerequisites by remember { mutableStateOf(initial.usePrerequisites) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun currentOptions(): DeckOptions = DeckOptions(
        newCardsPerDay = newLimit.toInt(),
        maximumReviewsPerDay = reviewLimit.toInt(),
        learningStepsMinutes = parseMinuteSteps(learningSteps),
        relearningStepsMinutes = parseMinuteSteps(relearningSteps),
        autoplayAudio = autoplay,
        maximumAnswerSeconds = answerSeconds.toInt(),
        confirmBeforeUndo = confirmBeforeUndo,
        desiredRetention = retention.toDouble() / 100.0,
        fsrsParameters = parameters.split(Regex("[,\\s]+"))
            .filter(String::isNotBlank).map(String::toDouble),
        schedulerAlgorithm = schedulerAlgorithm,
        fsrs7Parameters = fsrs7Parameters.split(Regex("[,\\s]+"))
            .filter(String::isNotBlank).map(String::toDouble),
        maximumIntervalDays = maximumInterval.toInt(),
        newCardGatherOrder = newGatherOrder,
        newCardSortOrder = newSortOrder,
        newReviewMixOrder = newMixOrder,
        interdayLearningMixOrder = interdayMixOrder,
        reviewSortOrder = reviewSortOrder,
        buryNewSiblings = buryNewSiblings,
        buryReviewSiblings = buryReviewSiblings,
        buryInterdayLearningSiblings = buryInterdaySiblings,
        usePrerequisites = usePrerequisites,
    ).validated()

    fun save() {
        if (saving || syncing) return
        val options = try {
            currentOptions()
        } catch (exception: Exception) {
            message = exception.message ?: "Check the option values"
            messageIsError = true
            return
        }
        saving = true
        message = null
        scope.launch {
            val error = onSave(selectedDeck, options)
            saving = false
            message = error ?: "Options saved on this device"
            messageIsError = error != null
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.width(940.dp).padding(bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("OPTIONS", color = KelmaDesktopColors.TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(selectedDeck, color = KelmaDesktopColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            DeckSelector(deckNames, selectedDeck, onSelectDeck)
            Button(
                onClick = ::save,
                enabled = !saving && !syncing,
                modifier = Modifier.padding(start = 12.dp).testTag("options-save"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = KelmaDesktopColors.Gold,
                    contentColor = KelmaDesktopColors.Background,
                ),
            ) { Text(if (saving) "Saving…" else "Save", fontWeight = FontWeight.Bold) }
        }
        message?.let {
            Text(
                it,
                modifier = Modifier.width(940.dp).padding(bottom = 10.dp),
                color = if (messageIsError) KelmaColors.Bad else KelmaDesktopColors.Accent,
                fontSize = 13.sp,
            )
        }
        Row(
            modifier = Modifier.width(940.dp).padding(bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OptionsSection("Appearance") {
                    ColorSchemeOption(desktop = true)
                    ReviewRoundTimerOption(desktop = true)
                    ReviewFinishedCountOption(desktop = true)
                }
                OptionsSection("Daily limits") {
                    NumberOption("New cards/day", newLimit, { newLimit = it }, "options-new-limit", OptionGuides.NewCardsPerDay)
                    NumberOption("Maximum reviews/day", reviewLimit, { reviewLimit = it }, guide = OptionGuides.MaximumReviewsPerDay)
                    DisabledOption("New cards ignore review limit")
                    DisabledOption("Limits start from top")
                }
                OptionsSection("New cards") {
                    TextOption("Learning steps", learningSteps, { learningSteps = it }, "1m 10m", guide = OptionGuides.LearningSteps)
                    DisabledOption("Insertion order")
                }
                OptionsSection("Lapses") {
                    TextOption("Relearning steps", relearningSteps, { relearningSteps = it }, "10m", guide = OptionGuides.RelearningSteps)
                    DisabledOption("Leech threshold")
                    DisabledOption("Leech action")
                }
                OptionsSection("Display order") {
                    val defaults = DeckOptions()
                    EnumOption(
                        "New card gather order", newGatherOrder, NewCardGatherOrder.entries,
                        { it.label }, { newGatherOrder = it }, "options-new-gather-order",
                        OptionGuides.NewCardGatherOrder, defaults.newCardGatherOrder,
                    )
                    EnumOption(
                        "New card sort order", newSortOrder, NewCardSortOrder.entries,
                        { it.label }, { newSortOrder = it }, "options-new-sort-order",
                        OptionGuides.NewCardSortOrder, defaults.newCardSortOrder,
                    )
                    EnumOption(
                        "New/review order", newMixOrder, QueueMixOrder.entries,
                        { it.label }, { newMixOrder = it }, "options-new-mix-order",
                        OptionGuides.NewReviewMix, defaults.newReviewMixOrder,
                    )
                    EnumOption(
                        "Interday learning/review order", interdayMixOrder, QueueMixOrder.entries,
                        { it.label }, { interdayMixOrder = it }, "options-interday-mix-order",
                        OptionGuides.InterdayLearningMix, defaults.interdayLearningMixOrder,
                    )
                    EnumOption(
                        "Review sort order", reviewSortOrder, ReviewSortOrder.entries,
                        { it.label }, { reviewSortOrder = it }, "options-review-sort-order",
                        OptionGuides.ReviewSortOrder, defaults.reviewSortOrder,
                    )
                }
                OptionsSection(schedulerAlgorithm.label) {
                    FixedSwitch("FSRS", true)
                    NumberOption("Desired retention (%)", retention, { retention = it }, "options-retention", OptionGuides.DesiredRetention)
                    if (schedulerAlgorithm == SchedulerAlgorithm.Fsrs7) {
                        TextOption(
                            "FSRS-7 parameters", fsrs7Parameters, { fsrs7Parameters = it },
                            "34 comma-separated values", minLines = 3, guide = OptionGuides.SchedulerParameters,
                        )
                    } else {
                        TextOption(
                            "FSRS parameters", parameters, { parameters = it },
                            "${schedulerAlgorithm.parameterCount} comma-separated values", minLines = 3,
                            guide = OptionGuides.SchedulerParameters,
                        )
                    }
                    OptionWhy(OptionGuides.Scheduler)
                    SchedulerSwitchControls(
                        accountAlgorithm = schedulerProfile.cloud?.effectiveAccountAlgorithm
                            ?: checkNotNull(schedulerProfile.local.settings.algorithm.profileName),
                        selected = schedulerAlgorithm,
                        signedIn = signedIn,
                        enabled = schedulerAlgorithm != SchedulerAlgorithm.Fsrs5 && !syncing,
                        compact = true,
                        onSelect = { schedulerAlgorithm = it },
                        onOptimizeFsrs7 = {
                            fsrs7Parameters = schedulerSwitch.optimizeFsrs7().joinToString(", ")
                            "FSRS-7 parameters optimized for your reviews"
                        },
                        onPreview = { schedulerSwitch.preview(currentOptions()) },
                        onApply = { publish, spreadDays -> schedulerSwitch.apply(currentOptions(), publish, spreadDays) },
                    )
                    SchedulerOptimizerControls(
                        state = schedulerOptimizer,
                        signedIn = signedIn,
                        enabled = schedulerAlgorithm == SchedulerAlgorithm.Fsrs6 && !syncing,
                        compact = true,
                        onStart = onStartOptimization,
                        onCancel = onCancelOptimization,
                        onApply = onApplyOptimizerCandidate,
                        onDiscard = onDiscardOptimizerCandidate,
                    )
                    DesktopAccountSchedulerProfileControls(
                        state = schedulerProfile,
                        signedIn = signedIn,
                        enabled = schedulerAlgorithm != SchedulerAlgorithm.Fsrs5 && !syncing,
                        onApplyCurrent = { publish ->
                            runCatching { onApplyAccountProfile(currentOptions(), publish) }
                                .getOrElse { it.message ?: "Check the scheduler profile values" }
                        },
                        onApplyCloud = onApplyCloudProfile,
                    )
                    rwkvModel?.let { DesktopRwkvModelSection(it) }
                    DisabledOption("Evaluate parameters")
                    DisabledOption("FSRS simulator")
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OptionsSection("Account study day") {
                    OptionWhy(OptionGuides.StudyDay)
                    DesktopStudyDayPolicyControls(
                        policy = studyDayPolicy,
                        signedIn = signedIn,
                        syncing = syncing,
                        onSave = onSaveStudyDayPolicy,
                    )
                }
                OptionsSection("Burying") {
                    ToggleOption("Bury new siblings", buryNewSiblings, "options-bury-new", OptionGuides.BuryNewSiblings) {
                        buryNewSiblings = it
                    }
                    ToggleOption("Bury review siblings", buryReviewSiblings, "options-bury-review", OptionGuides.BuryReviewSiblings) {
                        buryReviewSiblings = it
                    }
                    ToggleOption(
                        "Bury interday learning siblings",
                        buryInterdaySiblings,
                        "options-bury-interday",
                        OptionGuides.BuryInterdayLearningSiblings,
                    ) { buryInterdaySiblings = it }
                }
                OptionsSection("Prerequisites") {
                    ToggleOption(
                        "Hold back cards until their prerequisites",
                        usePrerequisites,
                        "options-prerequisites",
                        OptionGuides.Prerequisites,
                    ) { usePrerequisites = it }
                }
                OptionsSection("Audio") {
                    ToggleOption("Automatically play audio", autoplay, guide = OptionGuides.AutoplayAudio) { autoplay = it }
                    DisabledOption("Skip question audio when replaying answer")
                }
                OptionsSection("Timer") {
                    NumberOption("Maximum answer seconds", answerSeconds, { answerSeconds = it }, guide = OptionGuides.MaximumAnswerSeconds)
                    ToggleOption("Confirm before undo", confirmBeforeUndo, "options-confirm-undo", OptionGuides.ConfirmBeforeUndo) {
                        confirmBeforeUndo = it
                    }
                    DisabledOption("Show answer timer")
                    DisabledOption("Stop timer on answer")
                }
                OptionsSection("Auto advance") {
                    DisabledOption("Seconds to show question")
                    DisabledOption("Seconds to show answer")
                    DisabledOption("Wait for audio")
                    DisabledOption("Question action")
                    DisabledOption("Answer action")
                }
                OptionsSection("Easy days") {
                    listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
                        .forEach { day -> DisabledOption(day) }
                }
                OptionsSection("Advanced") {
                    NumberOption("Maximum interval (days)", maximumInterval, { maximumInterval = it }, guide = OptionGuides.MaximumInterval)
                    DisabledOption("Historical retention")
                    DisabledOption("Ignore reviews before")
                    DisabledOption("Custom scheduling")
                }
                OptionsSection("Presets") {
                    OptionWhy(OptionGuides.Presets)
                    DeckPresetControls(
                        state = deckPresets,
                        deckName = selectedDeck,
                        desktop = true,
                        currentOptions = ::currentOptions,
                        onAssign = onAssignPreset,
                        onCreate = onCreatePreset,
                        onClone = onClonePreset,
                        onRename = onRenamePreset,
                        onDelete = onDeletePreset,
                    )
                }
            }
        }
    }
}
