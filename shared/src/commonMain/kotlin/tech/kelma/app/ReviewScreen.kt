package tech.kelma.app

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.kelma.app.words.HardCardWords

internal data class ReviewMenuShortcut(
    val sequence: Long,
    val command: ReviewMenuCommand,
)

@Composable
fun ReviewScreen(
    deck: DeckSummary,
    syncing: Boolean,
    canUndo: Boolean,
    options: DeckOptions = DeckOptions(),
    schedules: Map<Long, LocalCardSchedule> = emptyMap(),
    dueDateOverrides: Map<Long, Long> = emptyMap(),
    studyDayPolicy: AccountStudyDayPolicy = AccountStudyDayPolicy(dayStartHour = 0),
    loadCardInfo: suspend (Long) -> ReviewCardInfo? = { null },
    loadMedia: (String) -> ByteArray? = { null },
    onSync: () -> Unit,
    onAdd: () -> Unit = {},
    onBrowse: () -> Unit = {},
    onOptions: () -> Unit = {},
    noteEditTarget: (Long) -> BrowseEditTarget? = { null },
    onSaveNoteEdit: suspend (BrowseNoteEdit) -> String? = { "Editing is not available." },
    onEditAttach: suspend (PickedMediaFile) -> String = { it.filename },
    onCardFlagged: suspend (Long, Int) -> String? = { _, _ -> null },
    onCardBuried: suspend (Long) -> String? = { null },
    onCardReset: suspend (Long) -> String? = { null },
    onCardDueDateSet: suspend (Long, Long) -> String? = { _, _ -> null },
    onCardSuspended: suspend (Long) -> String? = { null },
    /** The hard-card panel's lemmas for a note (forms, look-alikes, an example). */
    hardCardWordsSource: HardCardWordsSource = HardCardWordsSource.None,
    onNoteMarked: suspend (Long, Boolean) -> String? = { _, _ -> null },
    onNoteBuried: suspend (Long) -> String? = { null },
    onNoteSuspended: suspend (Long) -> String? = { null },
    onNoteCopied: suspend (Long) -> String? = { null },
    onNoteDeleted: suspend (Long) -> String? = { null },
    previewSchedule: (Long, Rating, Long) -> LocalCardSchedule? = { _, _, _ -> null },
    onCardReviewed: suspend (Long, Rating, Long) -> LocalCardSchedule?,
    onUndo: suspend () -> ReviewCard?,
    onBack: () -> Unit,
    clock: () -> Long = ::currentEpochMillis,
    desktopLayout: Boolean = isDesktopApp,
    /** The deck's day as the deck list showed it when the review began (its Done column), if known. */
    today: ReviewStreak? = null,
    /** The deck's day as it stands, with this review's finished cards: for the deck list the moment the review ends. */
    onDayDone: (ReviewStreak) -> Unit = {},
) {
    // Keyed on the policy's values, not the object: a reloaded snapshot (after an undo, for example) carries
    // an equal but new policy, and Compose compares unstable keys by instance, which restarted the session.
    // The deck's day when this review began, kept for the whole review: its finished cards are added to it as they go,
    // so stats reloaded meanwhile (they may hold some of this review's answers already) can't count them twice.
    val dayAtStart = remember(deck.id, studyDayPolicy.timezoneId, studyDayPolicy.dayStartHour) { today }
    var session by remember(deck.id, studyDayPolicy.timezoneId, studyDayPolicy.dayStartHour) {
        mutableStateOf(
            ReviewSession.start(
                deck.cards,
                schedules,
                clock(),
                dueDateOverrides,
                studyDayPolicy,
            ),
        )
    }
    var buriedCardIds by remember(deck.id) { mutableStateOf<Set<Long>>(emptySet()) }
    var buriedNoteGuids by remember(deck.id) { mutableStateOf<Set<String>>(emptySet()) }
    var savingReview by remember(deck.id) { mutableStateOf(false) }
    var reviewError by remember(deck.id) { mutableStateOf<String?>(null) }
    var showUndoConfirmation by remember(deck.id) { mutableStateOf(false) }
    var answerClock by remember(deck.id) { mutableStateOf(ReviewAnswerClock(clock())) }
    // This review round: from opening the reviewer, so it restarts whenever a review is entered again.
    val roundStartedAt = remember(deck.id) { clock() }
    var queueClockMillis by remember(deck.id) { mutableLongStateOf(clock()) }
    var ratingIntervals by remember(deck.id) { mutableStateOf<Map<Rating, String>>(emptyMap()) }
    var menuShortcutSequence by remember(deck.id) { mutableLongStateOf(0L) }
    var menuShortcut by remember(deck.id) { mutableStateOf<ReviewMenuShortcut?>(null) }
    var editTarget by remember(deck.id) { mutableStateOf<BrowseEditTarget?>(null) }
    // A card just missed a third time in its run (policy v6): the panel helps commit it to memory.
    var hardCard by remember(deck.id) { mutableStateOf<ReviewCard?>(null) }
    var hardCardWords by remember(deck.id) { mutableStateOf<HardCardWords?>(null) }
    LaunchedEffect(hardCard) {
        hardCardWords = null
        val card = hardCard ?: return@LaunchedEffect
        hardCard = withContext(Dispatchers.Default) { card.hydrateMedia(loadMedia) }
        hardCardWords = runCatching { hardCardWordsSource.load(card.noteGuid) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
    }
    val focusRequester = remember { FocusRequester() }
    // A typed-answer card's box takes the keyboard on its question side: plain keys type, not review.
    val typeAnswerInput = remember(session.currentCard?.id, session.reviewedCount) { TypeAnswerInput() }
    val typing = !session.showingAnswer && session.currentCard?.typeAnswer != null
    val scope = rememberCoroutineScope()

    val reveal = reveal@{
        if (savingReview || syncing || session.showingAnswer || session.isComplete) return@reveal
        val card = session.currentCard ?: return@reveal
        val previewedAtMillis = clock()
        ratingIntervals = Rating.entries.mapNotNull { rating ->
            previewSchedule(card.id, rating, previewedAtMillis)?.let { schedule ->
                rating to formatReviewInterval(schedule, previewedAtMillis)
            }
        }.toMap()
        session = session.revealAnswer()
    }
    val rate: (Rating) -> Unit = rate@{ rating ->
        val card = session.currentCard ?: return@rate
        if (savingReview || syncing || !session.showingAnswer) return@rate
        val duration = answerClock.elapsed(clock())
        savingReview = true
        reviewError = null
        scope.launch {
            try {
                val schedule = onCardReviewed(card.id, rating, duration)
                if (schedule != null) {
                    val now = clock()
                    session = session.answer(rating, schedule, now)
                    queueClockMillis = now
                    answerClock = answerClock.restarted(now)
                    if (schedule.reachedHardAgain(rating)) hardCard = card
                } else {
                    reviewError = "The review was not saved. Please try again."
                }
            } finally {
                savingReview = false
            }
        }
    }
    val setFlag: (ReviewFlag) -> Unit = flag@{ flag ->
        val card = session.currentCard ?: return@flag
        val previousFlag = card.flag
        session = session.mapCards { queued ->
            if (queued.id == card.id) queued.copy(flag = flag.value) else queued
        }
        reviewError = null
        scope.launch {
            onCardFlagged(card.id, flag.value)?.let { error ->
                session = session.mapCards { queued ->
                    if (queued.id == card.id && queued.flag == flag.value) {
                        queued.copy(flag = previousFlag)
                    } else {
                        queued
                    }
                }
                reviewError = error
            }
        }
    }
    /**
     * Runs a card or note action from the menu; when it succeeds, [leave] moves past the card or its whole
     * note (and [onLeft] records what was hidden). Failures stay on the card with the reason.
     */
    fun cardAction(
        failure: String,
        leave: ReviewLeave,
        onLeft: (ReviewCard) -> Unit = {},
        action: suspend (ReviewCard) -> String?,
    ) {
        val card = session.currentCard ?: return
        if (savingReview || syncing) return
        savingReview = true
        reviewError = null
        scope.launch {
            try {
                val error = action(card)
                if (error != null) {
                    reviewError = error
                } else if (leave != ReviewLeave.Stay) {
                    onLeft(card)
                    val now = clock()
                    session = if (leave == ReviewLeave.Note) session.buryCurrentNote(now) else session.buryCurrentCard(now)
                    queueClockMillis = now
                    answerClock = answerClock.restarted(now)
                }
            } catch (exception: Exception) {
                reviewError = exception.message ?: failure
            } finally {
                savingReview = false
            }
        }
    }
    val buryCard = { cardAction("Could not bury the card", ReviewLeave.Card) { onCardBuried(it.id) } }
    val resetCard = { cardAction("Could not reset the card", ReviewLeave.Card) { onCardReset(it.id) } }
    val setDueDate: (Long) -> Unit = { dueAtMillis ->
        cardAction("Could not set the due date", ReviewLeave.Card, onLeft = { buriedCardIds = buriedCardIds + it.id }) {
            onCardDueDateSet(it.id, dueAtMillis)
        }
    }
    val markNote = markNote@{
        val card = session.currentCard ?: return@markNote
        if (savingReview || syncing) return@markNote
        val marked = !card.noteMarked
        session = session.mapCards { queued ->
            if (queued.noteGuid == card.noteGuid) queued.copy(noteMarked = marked) else queued
        }
        reviewError = null
        scope.launch {
            val error = try {
                onNoteMarked(card.id, marked)
            } catch (exception: Exception) {
                exception.message ?: "Could not update the note mark"
            }
            if (error != null) {
                session = session.mapCards { queued ->
                    if (queued.noteGuid == card.noteGuid && queued.noteMarked == marked) {
                        queued.copy(noteMarked = !marked)
                    } else {
                        queued
                    }
                }
                reviewError = error
            }
        }
    }
    val buryNote = {
        val removedIds = session.currentCard?.let { card ->
            session.cards.filter { it.noteGuid.isNotEmpty() && it.noteGuid == card.noteGuid }
                .mapTo(mutableSetOf(), ReviewCard::id).ifEmpty { mutableSetOf(card.id) }
        }.orEmpty()
        cardAction(
            "Could not bury the note",
            ReviewLeave.Note,
            onLeft = { card ->
                if (card.noteGuid.isNotEmpty()) buriedNoteGuids = buriedNoteGuids + card.noteGuid
                buriedCardIds = buriedCardIds + removedIds
            },
        ) { onNoteBuried(it.id) }
    }
    val copyNote = { cardAction("Could not create the note copy", ReviewLeave.Stay) { onNoteCopied(it.id) } }
    val deleteNote = { cardAction("Could not delete the note", ReviewLeave.Note) { onNoteDeleted(it.id) } }
    val suspendCard = { cardAction("Could not suspend the card", ReviewLeave.Card) { onCardSuspended(it.id) } }
    val suspendNote = { cardAction("Could not suspend the note", ReviewLeave.Note) { onNoteSuspended(it.id) } }
    val undo = undo@{
        if (savingReview || syncing || !canUndo) return@undo
        savingReview = true
        reviewError = null
        scope.launch {
            try {
                val card = onUndo()
                if (card != null) {
                    session = session.restoreLastAnswer(card)
                    answerClock = answerClock.restarted(clock())
                } else {
                    reviewError = "There is no review to undo in this deck."
                }
            } finally {
                savingReview = false
            }
        }
    }
    val requestUndo = requestUndo@{
        if (savingReview || syncing || !canUndo) return@requestUndo
        if (options.confirmBeforeUndo) showUndoConfirmation = true else undo()
    }
    val openEditor = open@{
        if (savingReview || syncing || editTarget != null) return@open
        val card = session.currentCard ?: return@open
        val target = noteEditTarget(card.id)
        if (target == null) {
            reviewError = "This card's note is not available."
        } else {
            reviewError = null
            // Clear the dispatched menu command so remounting the card surface does not replay it.
            menuShortcut = null
            editTarget = target
        }
    }

    LaunchedEffect(deck.id) {
        if (desktopLayout && !typing) focusRequester.requestFocus()
    }
    LaunchedEffect(
        deck.cards,
        deck.newCount,
        deck.learningCount,
        deck.dueCount,
        schedules,
        dueDateOverrides,
        buriedCardIds,
        buriedNoteGuids,
        deck.waitingCardIds,
    ) {
        val visibleCards = deck.cards.filter { card ->
            card.id !in buriedCardIds && card.noteGuid !in buriedNoteGuids
        }
        val now = clock()
        session = session.followFrontier(visibleCards, deck.waitingCardIds, now)
            .reconcileLearningQueue(visibleCards, schedules, now, dueDateOverrides)
        queueClockMillis = now
    }
    LaunchedEffect(session.learningQueue, session.currentCard?.id) {
        while (session.isWaiting) {
            val now = clock()
            queueClockMillis = now
            val advanced = session.advanceTime(now)
            if (advanced.currentCard != null) {
                session = advanced
                break
            }
            val nextDue = session.nextLearningDueAtMillis ?: break
            delay((nextDue - now).coerceIn(1L, 1_000L))
        }
    }
    // A card's time runs from when its question appears until it is answered, through the answer side. It
    // must not restart when the answer is shown: that recorded only the answer side of every review.
    LaunchedEffect(session.currentCard?.id) {
        answerClock = answerClock.restarted(clock())
    }
    LaunchedEffect(session.currentCard?.id, session.showingAnswer) {
        if (desktopLayout && !typing) {
            delay(1L)
            focusRequester.requestFocus()
        }
    }
    val assistantPanel = rememberReviewAssistantPanel(deck.id)
    FollowReviewCard(assistantPanel, session.currentCard)
    val assistantEngaged = assistantPanel?.engaged(desktopLayout) == true
    LaunchedEffect(assistantEngaged) {
        answerClock = if (assistantEngaged) answerClock.paused(clock()) else answerClock.resumed(clock())
    }
    // Closing the panel gives the keyboard back to the card (or to its answer box).
    LaunchedEffect(assistantPanel?.open, assistantPanel?.expanded) {
        if (desktopLayout && assistantPanel?.open == false) {
            if (typing) typeAnswerInput.focusRequester.requestFocus() else focusRequester.requestFocus()
        }
    }
    val guidedReview = rememberGuidedReview(session.moment(canUndo, editing = editTarget != null), assistantPanel?.let { it::open })
    val reportDay by rememberUpdatedState(onDayDone)
    LaunchedEffect(dayAtStart, session.finishedCount) {
        dayAtStart?.let { day ->
            reportDay(day.copy(todayCardsDone = minOf(day.todayCards, day.todayCardsDone + session.finishedCount)))
        }
    }
    val answerTimer = AnswerTimerSpec(
        answerClock.startedAtMillis,
        options.maximumAnswerSeconds * 1_000L,
        roundStartedAt.takeIf { KelmaReviewRoundTimerState.enabled },
        session.finishedCount.takeIf { KelmaReviewFinishedCountState.enabled },
        answerClock.pausedAtMillis,
        liveDayShare(dayAtStart, session.finishedCount),
    )
    // Dialogs must not sit behind the desktop card's native browser view.
    val dialogOpen = showUndoConfirmation || hardCard != null || assistantPanel?.assistant?.model?.dialogOpen == true
    val nextRepeatDueAtMillis = session.nextLearningDueAtMillis
    val dispatchMenuCommand: (ReviewMenuCommand) -> Unit = { command ->
        menuShortcutSequence++
        menuShortcut = ReviewMenuShortcut(menuShortcutSequence, command)
    }
    PluginReviewerHook(PluginReviewerView(deck.name, session.currentCard?.id, session.showingAnswer, canUndo)) {
        when (it) {
            PluginRequest.Reviewer.ShowQuestion -> session = session.showQuestion()
            PluginRequest.Reviewer.ShowAnswer -> reveal()
            is PluginRequest.Reviewer.Answer -> rate(it.rating)
            PluginRequest.Reviewer.RestartTimer -> answerClock = answerClock.restarted(clock())
            PluginRequest.Reviewer.ReplayAudio ->
                dispatchMenuCommand(ReviewMenuCommand.Action(ReviewMoreAction.ReplayAudio))
            PluginRequest.Reviewer.Undo -> requestUndo()
        }
    }

    // The card area for either layout; the assistant panel sits beside it (desktop) or takes it (phones).
    val reviewBody: @Composable (Modifier) -> Unit = { bodyModifier ->
        ReviewWithAssistant(assistantPanel, desktopLayout, bodyModifier) { modifier ->
            ReviewBody(
                session = session,
                deck = deck,
                desktopLayout = desktopLayout,
                savingReview = savingReview || syncing,
                reviewError = reviewError,
                canUndo = canUndo,
                autoplayAudio = options.autoplayAudio,
                ratingIntervals = ratingIntervals,
                loadCardInfo = loadCardInfo,
                loadMedia = loadMedia,
                nextRepeatDueAtMillis = nextRepeatDueAtMillis,
                queueClockMillis = queueClockMillis,
                answerTimer = answerTimer,
                dialogOpen = dialogOpen,
                typeAnswerInput = typeAnswerInput,
                onReveal = reveal,
                onRate = rate,
                onUndo = requestUndo,
                onBuryCard = buryCard,
                onResetCard = resetCard,
                onSetDueDate = setDueDate,
                onMarkNote = markNote,
                onBuryNote = buryNote,
                onSuspendCard = suspendCard,
                onSuspendNote = suspendNote,
                onCopyNote = copyNote,
                onDeleteNote = deleteNote,
                onOptions = onOptions,
                onFlag = setFlag,
                menuShortcut = menuShortcut,
                onBack = onBack,
                editTarget = editTarget,
                onEditNote = openEditor,
                onEditAttach = onEditAttach,
                onSaveNoteEdit = onSaveNoteEdit,
                onEditClosed = { editTarget = null },
                modifier = modifier,
            )
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize().then(
            if (!desktopLayout) Modifier else Modifier
                .onPreviewKeyEvent { event ->
                    if (assistantPanel?.handleKey(event) == true) return@onPreviewKeyEvent true
                    // Typing in the panel must not answer or edit the card.
                    if (assistantPanel?.focused == true || assistantPanel?.expanded == true) return@onPreviewKeyEvent false
                    if (savingReview || syncing || editTarget != null) return@onPreviewKeyEvent false
                    if (typing && !event.isCtrlPressed && !event.isMetaPressed) return@onPreviewKeyEvent false
                    event.toReviewMenuCommand()?.let { command ->
                        dispatchMenuCommand(command)
                        return@onPreviewKeyEvent true
                    }
                    val shortcut = event.toReviewShortcut() ?: return@onPreviewKeyEvent false
                    if (!session.showingAnswer) {
                        if (shortcut == ReviewShortcut.Space) reveal() else return@onPreviewKeyEvent false
                    } else {
                        rate(shortcut.answerRating())
                    }
                    true
                }
                .focusRequester(focusRequester)
                .focusable(),
        ),
    ) {
        CompositionLocalProvider(
            LocalReviewAssistantPanel provides assistantPanel,
            LocalGuidedReview provides guidedReview,
            LocalOpenAssistant provides (assistantPanel?.let { panel -> panel::open } ?: LocalOpenAssistant.current),
        ) {
            when {
                assistantPanel?.expanded == true -> AssistantScreen(
                    assistantPanel.assistant.model,
                    AssistantNavigation(onBack, onAdd, onBrowse, onOptions, onSync, syncing, onBackToReview = assistantPanel::collapse),
                )
                desktopLayout -> Column(modifier = Modifier.safeContentPadding().fillMaxSize()) {
                    DesktopTopToolbar(
                        onDecks = { if (!savingReview) onBack() },
                        onSync = { if (!savingReview) onSync() },
                        onAdd = { if (!savingReview) onAdd() },
                        onBrowse = { if (!savingReview) onBrowse() },
                        onOptions = { if (!savingReview) onOptions() },
                        syncing = syncing || savingReview,
                        flush = true,
                    )
                    reviewBody(Modifier.weight(1f))
                }
                else -> Column(modifier = Modifier.safeContentPadding().fillMaxSize()) {
                    ReviewHeader(
                        deck = deck,
                        undoEnabled = canUndo && !savingReview && !syncing && editTarget == null,
                        moreEnabled = session.currentCard != null && !savingReview && !syncing && editTarget == null,
                        currentFlag = session.currentCard?.flag ?: 0,
                        currentNoteMarked = session.currentCard?.noteMarked == true,
                        onBack = { if (!savingReview) onBack() },
                        onUndo = requestUndo,
                        onMenuCommand = dispatchMenuCommand,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    reviewBody(Modifier.weight(1f))
                }
            }
        }
        hardCard?.let { card ->
            HardCardPanel(
                card = card,
                words = hardCardWords,
                onSaveHint = { hint ->
                    val target = noteEditTarget(card.id)
                    if (target == null) {
                        "This card's note is not available."
                    } else {
                        val fields = fieldsWithMemoryHint(target.fieldNames, target.values, hint)
                        onSaveNoteEdit(BrowseNoteEdit(target.row.noteGuid, fields, target.row.tags))
                    }
                },
                onClose = { hardCard = null },
            )
        }
        if (showUndoConfirmation) {
            UndoReviewConfirmationDialog(
                onConfirm = {
                    showUndoConfirmation = false
                    undo()
                },
                onDismiss = { showUndoConfirmation = false },
            )
        }
    }
}

@Composable
private fun ReviewBody(
    session: ReviewSession,
    deck: DeckSummary,
    desktopLayout: Boolean,
    savingReview: Boolean,
    reviewError: String?,
    canUndo: Boolean,
    autoplayAudio: Boolean,
    ratingIntervals: Map<Rating, String>,
    loadCardInfo: suspend (Long) -> ReviewCardInfo?,
    loadMedia: (String) -> ByteArray?,
    nextRepeatDueAtMillis: Long?,
    queueClockMillis: Long,
    answerTimer: AnswerTimerSpec? = null,
    dialogOpen: Boolean = false,
    typeAnswerInput: TypeAnswerInput,
    onReveal: () -> Unit,
    onRate: (Rating) -> Unit,
    onUndo: () -> Unit,
    onBuryCard: () -> Unit,
    onResetCard: () -> Unit,
    onSetDueDate: (Long) -> Unit,
    onMarkNote: () -> Unit,
    onBuryNote: () -> Unit,
    onSuspendCard: () -> Unit,
    onSuspendNote: () -> Unit,
    onCopyNote: () -> Unit,
    onDeleteNote: () -> Unit,
    onOptions: () -> Unit,
    onFlag: (ReviewFlag) -> Unit,
    menuShortcut: ReviewMenuShortcut?,
    onBack: () -> Unit,
    editTarget: BrowseEditTarget?,
    onEditNote: () -> Unit,
    onEditAttach: suspend (PickedMediaFile) -> String,
    onSaveNoteEdit: suspend (BrowseNoteEdit) -> String?,
    onEditClosed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        val noteEdit = editTarget
        when {
            noteEdit != null -> ReviewNoteEditor(
                target = noteEdit,
                onAttach = onEditAttach,
                onSave = onSaveNoteEdit,
                onClose = onEditClosed,
            )
            session.currentCard == null -> CompletionContent(
                cardCount = session.reviewedCount,
                canUndo = canUndo,
                showUndo = desktopLayout,
                savingReview = savingReview,
                nextRepeatDueAtMillis = nextRepeatDueAtMillis,
                nowMillis = queueClockMillis,
                onUndo = onUndo,
                onBack = onBack,
            )
            else -> CardContent(
                session = session,
                deck = deck,
                desktopLayout = desktopLayout,
                savingReview = savingReview,
                reviewError = reviewError,
                canUndo = canUndo,
                autoplayAudio = autoplayAudio,
                ratingIntervals = ratingIntervals,
                answerTimer = answerTimer,
                dialogOpen = dialogOpen,
                typeAnswerInput = typeAnswerInput,
                loadCardInfo = loadCardInfo,
                loadMedia = loadMedia,
                onReveal = onReveal,
                onRate = onRate,
                onUndo = onUndo,
                onBuryCard = onBuryCard,
                onResetCard = onResetCard,
                onSetDueDate = onSetDueDate,
                onMarkNote = onMarkNote,
                onBuryNote = onBuryNote,
                onSuspendCard = onSuspendCard,
                onSuspendNote = onSuspendNote,
                onCopyNote = onCopyNote,
                onDeleteNote = onDeleteNote,
                onOptions = onOptions,
                onFlag = onFlag,
                menuShortcut = menuShortcut,
                onEditNote = onEditNote,
            )
        }
    }
}

/** Where the reviewer goes after a successful card action: nowhere, past the card, or past its note. */
private enum class ReviewLeave { Stay, Card, Note }
