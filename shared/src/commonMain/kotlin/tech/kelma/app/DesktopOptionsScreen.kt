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
import androidx.compose.runtime.CompositionLocalProvider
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
internal fun DesktopOptionsScreen(
    deckNames: List<String>,
    optionsByDeck: Map<String, DeckOptions>,
    syncing: Boolean,
    schedulerProfile: SchedulerProfileState = SchedulerProfileState(),
    studyDayPolicy: AccountStudyDayPolicy = AccountStudyDayPolicy.systemDefault(),
    schedulerOptimizer: SchedulerOptimizerState = SchedulerOptimizerState(),
    deckPresets: DeckPresetState = DeckPresetState(),
    signedIn: Boolean = false,
    initialDeckName: String? = null,
    /** The part to show first (outlined), when the learner was sent here for it. */
    initialSection: OptionsSectionId? = null,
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
    showAdvanced: Boolean = true,
    onShowAdvancedChange: ((Boolean) -> Unit)? = null,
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
                if (showAdvanced) {
                    Button(onClick = onNoteTypes, modifier = Modifier.testTag("desktop-note-types")) {
                        Text("Note types")
                    }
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
                    CompositionLocalProvider(LocalOptionsTarget provides initialSection) {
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
                        showAdvanced = showAdvanced,
                        onShowAdvancedChange = onShowAdvancedChange,
                    )
                    }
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
    showAdvanced: Boolean,
    onShowAdvancedChange: ((Boolean) -> Unit)?,
) {
    val draft = remember { DeckOptionsDraft(initial) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun currentOptions(): DeckOptions = draft.options()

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
        onShowAdvancedChange?.let { AdvancedOptionsSwitch(showAdvanced, it, Modifier.width(940.dp).padding(bottom = 14.dp)) }
        if (!showAdvanced) {
            DesktopBasicOptions(draft, Modifier.width(940.dp).padding(bottom = 28.dp))
            return@Column
        }
        Row(
            modifier = Modifier.width(940.dp).padding(bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OptionsSection("Appearance", listOf(OptionsSectionId.Appearance)) {
                    ColorSchemeOption(desktop = true)
                    ReviewRoundTimerOption(desktop = true)
                    ReviewFinishedCountOption(desktop = true)
                }
                OptionsSection("Daily limits", listOf(OptionsSectionId.DailyLimits)) {
                    NumberOption("New cards/day", draft.newLimit, { draft.newLimit = it }, "options-new-limit", OptionGuides.NewCardsPerDay)
                    NumberOption("Maximum reviews/day", draft.reviewLimit, { draft.reviewLimit = it }, guide = OptionGuides.MaximumReviewsPerDay)
                    DisabledOption("New cards ignore review limit")
                    DisabledOption("Limits start from top")
                }
                OptionsSection("New cards", listOf(OptionsSectionId.LearningSteps)) {
                    TextOption("Learning steps", draft.learningSteps, { draft.learningSteps = it }, "1m 10m", guide = OptionGuides.LearningSteps)
                    DisabledOption("Insertion order")
                }
                OptionsSection("Lapses") {
                    TextOption("Relearning steps", draft.relearningSteps, { draft.relearningSteps = it }, "10m", guide = OptionGuides.RelearningSteps)
                    DisabledOption("Leech threshold")
                    DisabledOption("Leech action")
                }
                OptionsSection("Display order", listOf(OptionsSectionId.DisplayOrder)) {
                    val defaults = DeckOptions()
                    EnumOption(
                        "New card gather order", draft.newGatherOrder, NewCardGatherOrder.entries,
                        { it.label }, { draft.newGatherOrder = it }, "options-new-gather-order",
                        OptionGuides.NewCardGatherOrder, defaults.newCardGatherOrder,
                    )
                    EnumOption(
                        "New card sort order", draft.newSortOrder, NewCardSortOrder.entries,
                        { it.label }, { draft.newSortOrder = it }, "options-new-sort-order",
                        OptionGuides.NewCardSortOrder, defaults.newCardSortOrder,
                    )
                    EnumOption(
                        "New/review order", draft.newMixOrder, QueueMixOrder.entries,
                        { it.label }, { draft.newMixOrder = it }, "options-new-mix-order",
                        OptionGuides.NewReviewMix, defaults.newReviewMixOrder,
                    )
                    EnumOption(
                        "Interday learning/review order", draft.interdayMixOrder, QueueMixOrder.entries,
                        { it.label }, { draft.interdayMixOrder = it }, "options-interday-mix-order",
                        OptionGuides.InterdayLearningMix, defaults.interdayLearningMixOrder,
                    )
                    EnumOption(
                        "Review sort order", draft.reviewSortOrder, ReviewSortOrder.entries,
                        { it.label }, { draft.reviewSortOrder = it }, "options-review-sort-order",
                        OptionGuides.ReviewSortOrder, defaults.reviewSortOrder,
                    )
                }
                OptionsSection(draft.schedulerAlgorithm.label, listOf(OptionsSectionId.Retention, OptionsSectionId.Scheduler)) {
                    FixedSwitch("FSRS", true)
                    NumberOption("Desired retention (%)", draft.retention, { draft.retention = it }, "options-retention", OptionGuides.DesiredRetention)
                    if (draft.schedulerAlgorithm == SchedulerAlgorithm.Fsrs7) {
                        TextOption(
                            "FSRS-7 parameters", draft.fsrs7Parameters, { draft.fsrs7Parameters = it },
                            "34 comma-separated values", minLines = 3, guide = OptionGuides.SchedulerParameters,
                        )
                    } else {
                        TextOption(
                            "FSRS parameters", draft.parameters, { draft.parameters = it },
                            "${draft.schedulerAlgorithm.parameterCount} comma-separated values", minLines = 3,
                            guide = OptionGuides.SchedulerParameters,
                        )
                    }
                    OptionWhy(OptionGuides.Scheduler)
                    KelmaTip(Tip.FsrsSwitch)
                    SchedulerSwitchControls(
                        accountAlgorithm = schedulerProfile.cloud?.effectiveAccountAlgorithm
                            ?: checkNotNull(schedulerProfile.local.settings.algorithm.profileName),
                        selected = draft.schedulerAlgorithm,
                        signedIn = signedIn,
                        enabled = draft.schedulerAlgorithm != SchedulerAlgorithm.Fsrs5 && !syncing,
                        compact = true,
                        onSelect = { draft.schedulerAlgorithm = it },
                        onOptimizeFsrs7 = {
                            draft.fsrs7Parameters = schedulerSwitch.optimizeFsrs7().joinToString(", ")
                            "FSRS-7 parameters optimized for your reviews"
                        },
                        onPreview = { schedulerSwitch.preview(currentOptions()) },
                        onApply = { publish, spreadDays -> schedulerSwitch.apply(currentOptions(), publish, spreadDays) },
                        spreading = schedulerProfile.local.settings.enableFuzzing,
                        onSetSpreading = schedulerSwitch.setSpreading,
                    )
                    // FSRS-6's own optimizer, only for an account still on FSRS-6 (FSRS-7 optimizes above).
                    if (draft.schedulerAlgorithm == SchedulerAlgorithm.Fsrs6) {
                        SchedulerOptimizerControls(
                            state = schedulerOptimizer,
                            signedIn = signedIn,
                            enabled = !syncing,
                            compact = true,
                            onStart = onStartOptimization,
                            onCancel = onCancelOptimization,
                            onApply = onApplyOptimizerCandidate,
                            onDiscard = onDiscardOptimizerCandidate,
                        )
                    }
                    DesktopAccountSchedulerProfileControls(
                        state = schedulerProfile,
                        signedIn = signedIn,
                        enabled = draft.schedulerAlgorithm != SchedulerAlgorithm.Fsrs5 && !syncing,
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
                OptionsSection("Account study day", listOf(OptionsSectionId.StudyDay)) {
                    OptionWhy(OptionGuides.StudyDay)
                    DesktopStudyDayPolicyControls(
                        policy = studyDayPolicy,
                        signedIn = signedIn,
                        syncing = syncing,
                        onSave = onSaveStudyDayPolicy,
                    )
                }
                OptionsSection("Burying", listOf(OptionsSectionId.Burying)) {
                    ToggleOption("Bury new siblings", draft.buryNewSiblings, "options-bury-new", OptionGuides.BuryNewSiblings) {
                        draft.buryNewSiblings = it
                    }
                    ToggleOption("Bury review siblings", draft.buryReviewSiblings, "options-bury-review", OptionGuides.BuryReviewSiblings) {
                        draft.buryReviewSiblings = it
                    }
                    ToggleOption(
                        "Bury interday learning siblings",
                        draft.buryInterdaySiblings,
                        "options-bury-interday",
                        OptionGuides.BuryInterdayLearningSiblings,
                    ) { draft.buryInterdaySiblings = it }
                }
                OptionsSection("Prerequisites", listOf(OptionsSectionId.Prerequisites)) {
                    ToggleOption(
                        "Hold back cards until their prerequisites",
                        draft.usePrerequisites,
                        "options-prerequisites",
                        OptionGuides.Prerequisites,
                    ) { draft.usePrerequisites = it }
                }
                OptionsSection("Audio", listOf(OptionsSectionId.AudioAndTimer)) {
                    ToggleOption("Automatically play audio", draft.autoplay, guide = OptionGuides.AutoplayAudio) { draft.autoplay = it }
                    DisabledOption("Skip question audio when replaying answer")
                }
                OptionsSection("Timer") {
                    NumberOption("Maximum answer seconds", draft.answerSeconds, { draft.answerSeconds = it }, guide = OptionGuides.MaximumAnswerSeconds)
                    ToggleOption("Confirm before undo", draft.confirmBeforeUndo, "options-confirm-undo", OptionGuides.ConfirmBeforeUndo) {
                        draft.confirmBeforeUndo = it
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
                    NumberOption("Maximum interval (days)", draft.maximumInterval, { draft.maximumInterval = it }, guide = OptionGuides.MaximumInterval)
                    DisabledOption("Historical retention")
                    DisabledOption("Ignore reviews before")
                    DisabledOption("Custom scheduling")
                }
                OptionsSection("Presets", listOf(OptionsSectionId.Presets)) {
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
