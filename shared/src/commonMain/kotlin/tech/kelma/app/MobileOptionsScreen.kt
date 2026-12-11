package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
internal fun MobileOptionsScreen(
    deckNames: List<String>,
    optionsByDeck: Map<String, DeckOptions>,
    syncing: Boolean,
    schedulerProfile: SchedulerProfileState = SchedulerProfileState(),
    studyDayPolicy: AccountStudyDayPolicy = AccountStudyDayPolicy.systemDefault(),
    schedulerOptimizer: SchedulerOptimizerState = SchedulerOptimizerState(),
    deckPresets: DeckPresetState = DeckPresetState(),
    signedIn: Boolean = false,
    initialDeckName: String?,
    /** The part to show first (outlined), when the learner was sent here for it. */
    initialSection: OptionsSectionId? = null,
    onDecks: () -> Unit,
    onBrowse: () -> Unit,
    onAdd: () -> Unit,
    onSyncLog: () -> Unit,
    onSyncNow: () -> Unit,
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
        mutableStateOf(initialDeckName?.takeIf { requested ->
            deckNames.any { it.equals(requested, ignoreCase = true) }
        } ?: deckNames.firstOrNull().orEmpty())
    }
    Scaffold(
        containerColor = KelmaColors.Background,
        topBar = {
            MobileOptionsTopBar(syncing, onSyncNow, onNoteTypes.takeIf { showAdvanced }, onPlugins)
        },
        bottomBar = {
            MobileBottomNavigation(
                selected = MobileCollectionTab.Options,
                onDecks = onDecks,
                onBrowse = onBrowse,
                onAdd = onAdd,
                onOptions = {},
                onSyncLog = onSyncLog,
            )
        },
    ) { padding ->
        if (selectedDeck.isBlank()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Create a deck before configuring options", color = KelmaColors.TextSecondary)
            }
        } else {
            key(selectedDeck, optionsByDeck[selectedDeck], studyDayPolicy) {
                CompositionLocalProvider(LocalOptionsTarget provides initialSection) {
                MobileDeckOptionsEditor(
                    modifier = Modifier.padding(padding),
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

@Composable
private fun MobileOptionsTopBar(
    syncing: Boolean,
    onSync: () -> Unit,
    onNoteTypes: (() -> Unit)?,
    onPlugins: (() -> Unit)?,
) {
    Surface(modifier = Modifier.statusBarsPadding(), color = KelmaColors.Background) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Options", Modifier.weight(1f), color = KelmaColors.TextPrimary,
                fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            onNoteTypes?.let { openNoteTypes ->
                TextButton(onClick = openNoteTypes, modifier = Modifier.testTag("mobile-note-types")) {
                    Text("Note types", color = KelmaColors.GoldSoft, fontWeight = FontWeight.SemiBold)
                }
            }
            onPlugins?.let { openPlugins ->
                IconButton(onClick = openPlugins) {
                    Icon(Icons.Rounded.Extension, contentDescription = "Plugins", tint = KelmaColors.GoldSoft)
                }
            }
            IconButton(onClick = onSync, enabled = !syncing) {
                if (syncing) CircularProgressIndicator(Modifier.size(22.dp), color = KelmaColors.Gold, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Sync, contentDescription = "Sync now", tint = KelmaColors.GoldSoft)
            }
        }
    }
}

@Composable
private fun MobileDeckOptionsEditor(
    modifier: Modifier,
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
        val value = try {
            currentOptions()
        } catch (exception: Exception) {
            message = exception.message ?: "Check the option values"
            messageIsError = true
            return
        }
        saving = true
        scope.launch {
            val error = onSave(selectedDeck, value)
            saving = false
            message = error ?: "Options saved on this device"
            messageIsError = error != null
        }
    }

    val scrollState = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxSize()
            .platformPointerScroll(scrollState)
            .verticalScroll(scrollState)
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp)
            .testTag("mobile-options-list"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Deck options", color = KelmaColors.TextPrimary, fontSize = 30.sp,
            lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold)
        Text("Scheduling changes apply to this deck", Modifier.padding(top = 4.dp),
            color = KelmaColors.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp)
        MobileDeckSelector(deckNames, selectedDeck, onSelectDeck)
        message?.let { text ->
            Text(text, color = if (messageIsError) KelmaColors.Bad else KelmaColors.Good,
                fontSize = 14.sp, lineHeight = 20.sp)
        }
        onShowAdvancedChange?.let { AdvancedOptionsSwitch(showAdvanced, it) }
        if (!showAdvanced) {
            MobileBasicOptions(draft)
            MobileSaveButton(saving, syncing, ::save)
            return@Column
        }
        MobileOptionSection("Appearance", shows = listOf(OptionsSectionId.Appearance)) {
            ColorSchemeOption(desktop = false)
            ReviewRoundTimerOption(desktop = false)
            ReviewFinishedCountOption(desktop = false)
        }
        MobileOptionSection("Account study day", shows = listOf(OptionsSectionId.StudyDay)) {
            MobileOptionWhy(OptionGuides.StudyDay)
            MobileStudyDayPolicyControls(
                policy = studyDayPolicy,
                signedIn = signedIn,
                syncing = syncing,
                onSave = onSaveStudyDayPolicy,
            )
        }
        MobileOptionSection("Daily limits", shows = listOf(OptionsSectionId.DailyLimits)) {
            MobileOptionField("New cards per day", draft.newLimit, { draft.newLimit = it }, "mobile-options-new-limit", guide = OptionGuides.NewCardsPerDay)
            MobileOptionField("Maximum reviews per day", draft.reviewLimit, { draft.reviewLimit = it }, guide = OptionGuides.MaximumReviewsPerDay)
        }
        MobileOptionSection("Learning", shows = listOf(OptionsSectionId.LearningSteps)) {
            MobileOptionField("Learning steps", draft.learningSteps, { draft.learningSteps = it }, guide = OptionGuides.LearningSteps)
            MobileOptionField("Relearning step", draft.relearningSteps, { draft.relearningSteps = it }, guide = OptionGuides.RelearningSteps)
        }
        MobileOptionSection("Sibling burying", shows = listOf(OptionsSectionId.Burying)) {
            MobileToggleOption("Bury new siblings", draft.buryNewSiblings, "mobile-options-bury-new", OptionGuides.BuryNewSiblings) {
                draft.buryNewSiblings = it
            }
            MobileToggleOption("Bury review siblings", draft.buryReviewSiblings, "mobile-options-bury-review", OptionGuides.BuryReviewSiblings) {
                draft.buryReviewSiblings = it
            }
            MobileToggleOption(
                "Bury interday learning siblings",
                draft.buryInterdaySiblings,
                "mobile-options-bury-interday",
                OptionGuides.BuryInterdayLearningSiblings,
            ) { draft.buryInterdaySiblings = it }
        }
        MobileOptionSection("Prerequisites", shows = listOf(OptionsSectionId.Prerequisites)) {
            MobileToggleOption(
                "Hold back cards until their prerequisites",
                draft.usePrerequisites,
                "mobile-options-prerequisites",
                OptionGuides.Prerequisites,
            ) { draft.usePrerequisites = it }
        }
        MobileOptionSection("Audio and timer", shows = listOf(OptionsSectionId.AudioAndTimer)) {
            MobileToggleOption("Automatically play audio", draft.autoplay, "mobile-options-autoplay", OptionGuides.AutoplayAudio) {
                draft.autoplay = it
            }
            MobileOptionField("Maximum answer seconds", draft.answerSeconds, { draft.answerSeconds = it }, guide = OptionGuides.MaximumAnswerSeconds)
        }
        MobileOptionSection("Review actions") {
            MobileToggleOption(
                "Confirm before undo",
                draft.confirmBeforeUndo,
                "mobile-options-confirm-undo",
                OptionGuides.ConfirmBeforeUndo,
            ) { draft.confirmBeforeUndo = it }
        }
        MobileOptionSection("Display order", shows = listOf(OptionsSectionId.DisplayOrder)) {
            val defaults = DeckOptions()
            MobileEnumOption(
                "New card gather order", draft.newGatherOrder, NewCardGatherOrder.entries,
                { it.label }, { draft.newGatherOrder = it }, "mobile-options-new-gather-order",
                OptionGuides.NewCardGatherOrder, defaults.newCardGatherOrder,
            )
            MobileEnumOption(
                "New card sort order", draft.newSortOrder, NewCardSortOrder.entries,
                { it.label }, { draft.newSortOrder = it }, "mobile-options-new-sort-order",
                OptionGuides.NewCardSortOrder, defaults.newCardSortOrder,
            )
            MobileEnumOption(
                "New/review order", draft.newMixOrder, QueueMixOrder.entries,
                { it.label }, { draft.newMixOrder = it }, "mobile-options-new-mix-order",
                OptionGuides.NewReviewMix, defaults.newReviewMixOrder,
            )
            MobileEnumOption(
                "Interday learning/review order", draft.interdayMixOrder, QueueMixOrder.entries,
                { it.label }, { draft.interdayMixOrder = it }, "mobile-options-interday-mix-order",
                OptionGuides.InterdayLearningMix, defaults.interdayLearningMixOrder,
            )
            MobileEnumOption(
                "Review sort order", draft.reviewSortOrder, ReviewSortOrder.entries,
                { it.label }, { draft.reviewSortOrder = it }, "mobile-options-review-sort-order",
                OptionGuides.ReviewSortOrder, defaults.reviewSortOrder,
            )
        }
        MobileOptionSection(draft.schedulerAlgorithm.label, shows = listOf(OptionsSectionId.Retention, OptionsSectionId.Scheduler)) {
            MobileOptionField("Desired retention (%)", draft.retention, { draft.retention = it }, "mobile-options-retention",
                guide = OptionGuides.DesiredRetention)
            if (draft.schedulerAlgorithm == SchedulerAlgorithm.Fsrs7) {
                MobileOptionField("FSRS-7 parameters", draft.fsrs7Parameters, { draft.fsrs7Parameters = it },
                    supporting = "34 comma-separated values.", minLines = 3, guide = OptionGuides.SchedulerParameters)
            } else {
                MobileOptionField("FSRS parameters", draft.parameters, { draft.parameters = it },
                    supporting = "${draft.schedulerAlgorithm.parameterCount} comma-separated values.", minLines = 3,
                    guide = OptionGuides.SchedulerParameters)
            }
            MobileOptionField("Maximum interval (days)", draft.maximumInterval, { draft.maximumInterval = it }, guide = OptionGuides.MaximumInterval)
            MobileOptionWhy(OptionGuides.Scheduler)
            KelmaTip(Tip.FsrsSwitch)
            SchedulerSwitchControls(
                accountAlgorithm = schedulerProfile.cloud?.effectiveAccountAlgorithm
                    ?: checkNotNull(schedulerProfile.local.settings.algorithm.profileName),
                selected = draft.schedulerAlgorithm,
                signedIn = signedIn,
                enabled = draft.schedulerAlgorithm != SchedulerAlgorithm.Fsrs5 && !syncing,
                compact = false,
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
                    compact = false,
                    onStart = onStartOptimization,
                    onCancel = onCancelOptimization,
                    onApply = onApplyOptimizerCandidate,
                    onDiscard = onDiscardOptimizerCandidate,
                )
            }
            MobileAccountSchedulerProfileControls(
                state = schedulerProfile,
                signedIn = signedIn,
                enabled = draft.schedulerAlgorithm != SchedulerAlgorithm.Fsrs5 && !syncing,
                onApplyCurrent = { publish ->
                    runCatching { onApplyAccountProfile(currentOptions(), publish) }
                        .getOrElse { it.message ?: "Check the scheduler profile values" }
                },
                onApplyCloud = onApplyCloudProfile,
            )
            rwkvModel?.let { MobileRwkvModelSection(it) }
        }
        MobileOptionSection("Presets", shows = listOf(OptionsSectionId.Presets)) {
            MobileOptionWhy(OptionGuides.Presets)
            DeckPresetControls(
                state = deckPresets,
                deckName = selectedDeck,
                desktop = false,
                currentOptions = ::currentOptions,
                onAssign = onAssignPreset,
                onCreate = onCreatePreset,
                onClone = onClonePreset,
                onRename = onRenamePreset,
                onDelete = onDeletePreset,
            )
        }
        MobileOptionSection("Coming later", muted = true) {
            listOf("Easy days", "Auto advance", "Custom scheduling").forEach {
                Text(it, color = KelmaColors.TextMuted, fontSize = 14.sp, lineHeight = 22.sp)
            }
        }
        MobileSaveButton(saving, syncing, ::save)
    }
}

@Composable
private fun MobileSaveButton(saving: Boolean, syncing: Boolean, onSave: () -> Unit) {
    Button(
        onClick = onSave,
        enabled = !saving && !syncing,
        modifier = Modifier.fillMaxWidth().testTag("mobile-options-save"),
    ) { Text(if (saving) "Saving…" else "Save options", fontWeight = FontWeight.Bold) }
}

@Composable
private fun MobileDeckSelector(names: List<String>, selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            Modifier.fillMaxWidth().clickable { expanded = true },
            color = KelmaColors.Surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, KelmaColors.SurfaceBorder),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(selected, Modifier.weight(1f), color = KelmaColors.TextPrimary, fontSize = 16.sp)
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Choose deck", tint = KelmaColors.TextSecondary)
            }
        }
        DropdownMenu(expanded, { expanded = false }) {
            names.forEach { name ->
                DropdownMenuItem(text = { Text(name) }, onClick = { expanded = false; onSelect(name) })
            }
        }
    }
}
