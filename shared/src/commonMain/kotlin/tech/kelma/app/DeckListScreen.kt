package tech.kelma.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun DeckListScreen(
    decks: List<DeckSummary>,
    loading: Boolean = false,
    signedIn: Boolean,
    activeAccountUsername: String?,
    activeAccountServer: String? = null,
    syncing: Boolean,
    syncMessage: String?,
    syncMessageIsError: Boolean,
    storageFull: KelmaStorageFull? = null,
    studiedToday: Int,
    studiedMillisToday: Long = 0,
    localCardCount: Int,
    syncSummary: KelmaSyncSummaryState = KelmaSyncSummaryState.Loading,
    canUndo: Boolean,
    collapsedDeckIds: Set<String> = emptySet(),
    onDeckCollapsedChange: (String, Boolean) -> Unit = { _, _ -> },
    confirmBeforeUndo: Boolean = true,
    onUndo: () -> Unit,
    onAdd: () -> Unit,
    onCreateDeck: suspend (String) -> String?,
    deckManagement: DeckManagementActions,
    onBrowse: () -> Unit,
    onOptions: () -> Unit,
    onImportFile: () -> Unit,
    onExportCollection: () -> Unit,
    onOpenDeck: (DeckSummary) -> Unit,
    onSignIn: () -> Unit,
    onSync: () -> Unit,
    onOpenSync: () -> Unit,
    onSwitchAccount: () -> Unit,
    onSignOut: () -> Unit,
    onRemoveFromDevice: () -> Unit,
    onDeleteKelmaAccount: (String) -> Unit,
    studyPaceMillis: Long? = null,
    onHelp: () -> Unit = {},
    onTryStarterDeck: (() -> Unit)? = null,
    deckStreaks: Map<String, ReviewStreak> = emptyMap(),
) {
    var showGetShared by remember { mutableStateOf(false) }
    val summary = deckListSummary(remainingStudyCards(decks), studiedToday, studiedMillisToday, studyPaceMillis)
    var showUndoConfirmation by remember { mutableStateOf(false) }
    var showAccountControls by remember { mutableStateOf(false) }
    val requestUndo = {
        if (canUndo && !syncing) {
            if (confirmBeforeUndo) showUndoConfirmation = true else onUndo()
        }
    }
    val uriHandler = LocalUriHandler.current
    // Sync marks only with an account: without one, sync is optional and nothing is waiting for it.
    CompositionLocalProvider(LocalDeckSyncMarks provides signedIn) {
        if (isDesktopApp) {
            DesktopDeckListScreen(
                decks = decks,
                loading = loading,
                signedIn = signedIn,
                syncing = syncing,
                syncMessage = syncMessage,
                syncMessageIsError = syncMessageIsError,
                storageFull = storageFull,
                summary = summary,
                localCardCount = localCardCount,
                syncSummary = syncSummary,
                canUndo = canUndo && !syncing,
                collapsedDeckIds = collapsedDeckIds,
                onDeckCollapsedChange = onDeckCollapsedChange,
                onUndo = requestUndo,
                onAdd = onAdd,
                onCreateDeck = onCreateDeck,
                deckManagement = deckManagement,
                onBrowse = onBrowse,
                onOptions = onOptions,
                onImportFile = onImportFile,
                onExportCollection = onExportCollection,
                onGetShared = { showGetShared = true },
                onOpenDeck = onOpenDeck,
                onSignIn = onSignIn,
                onSync = onOpenSync,
                onSyncNow = onSync,
                onAccount = { showAccountControls = true },
                onHelp = onHelp,
                onTryStarterDeck = onTryStarterDeck,
                deckStreaks = deckStreaks,
            )
        } else {
            MobileDeckListScreen(
                decks = decks,
                loading = loading,
                signedIn = signedIn,
                syncing = syncing,
                syncMessage = syncMessage,
                syncMessageIsError = syncMessageIsError,
                storageFull = storageFull,
                studiedSummary = summary,
                canUndo = canUndo,
                collapsedDeckIds = collapsedDeckIds,
                onDeckCollapsedChange = onDeckCollapsedChange,
                onUndo = requestUndo,
                onAdd = onAdd,
                onBrowse = onBrowse,
                onOptions = onOptions,
                onImportFile = onImportFile,
                onExportCollection = onExportCollection,
                onGetShared = { showGetShared = true },
                onOpenDeck = onOpenDeck,
                onSignIn = onSignIn,
                onSync = onSync,
                onOpenSync = onOpenSync,
                onOpenAccount = { showAccountControls = true },
                onHelp = onHelp,
                deckManagement = deckManagement,
                deckStreaks = deckStreaks,
                emptyActions = EmptyDeckListActions(onImportFile, onCreate = onAdd, onStarterDeck = onTryStarterDeck),
            )
        }
    }
    if (showUndoConfirmation) {
        UndoReviewConfirmationDialog(
            onConfirm = {
                showUndoConfirmation = false
                if (canUndo && !syncing) onUndo()
            },
            onDismiss = { showUndoConfirmation = false },
        )
    }
    if (showGetShared) {
        GetSharedDecksDialog(
            onOpenUri = uriHandler::openUri,
            onDismiss = { showGetShared = false },
        )
    }
    if (showAccountControls) {
        AccountLegalControlsDialog(
            signedIn = signedIn,
            username = activeAccountUsername.takeIf { signedIn },
            server = activeAccountServer.takeIf { signedIn },
            working = syncing,
            onChooseAccount = {
                showAccountControls = false
                onSignIn()
            },
            onSwitchAccount = {
                showAccountControls = false
                onSwitchAccount()
            },
            onSignOut = {
                showAccountControls = false
                onSignOut()
            },
            onRemoveFromDevice = {
                showAccountControls = false
                onRemoveFromDevice()
            },
            onDeleteKelmaAccount = { password ->
                showAccountControls = false
                onDeleteKelmaAccount(password)
            },
            onOpenUri = uriHandler::openUri,
            onDismiss = { showAccountControls = false },
        )
    }
}

@Composable
internal fun MobileDeckListScreen(
    decks: List<DeckSummary>,
    loading: Boolean,
    signedIn: Boolean,
    syncing: Boolean,
    syncMessage: String?,
    syncMessageIsError: Boolean,
    storageFull: KelmaStorageFull?,
    studiedSummary: String,
    canUndo: Boolean,
    collapsedDeckIds: Set<String>,
    onDeckCollapsedChange: (String, Boolean) -> Unit,
    onUndo: () -> Unit,
    onAdd: () -> Unit,
    onBrowse: () -> Unit,
    onOptions: () -> Unit,
    onImportFile: () -> Unit,
    onExportCollection: () -> Unit,
    onGetShared: () -> Unit,
    onOpenDeck: (DeckSummary) -> Unit,
    onSignIn: () -> Unit,
    onSync: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenAccount: () -> Unit,
    onHelp: () -> Unit,
    deckManagement: DeckManagementActions,
    deckStreaks: Map<String, ReviewStreak>,
    emptyActions: EmptyDeckListActions,
) {
    val deckListState = rememberLazyListState()
    val rows = remember(decks, collapsedDeckIds) { deckListRows(decks, collapsedDeckIds) }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = KelmaColors.Background,
        topBar = {
            MobileToolbar(
                signedIn,
                syncing,
                canUndo,
                onSignIn,
                onSync,
                onOpenAccount,
                onUndo,
                onImportFile,
                onExportCollection,
                onGetShared,
                onHelp,
            )
        },
        bottomBar = {
            MobileBottomNavigation(
                selected = MobileCollectionTab.Decks,
                onDecks = {},
                onBrowse = onBrowse,
                onAdd = onAdd,
                onOptions = onOptions,
                onSyncLog = onOpenSync,
            )
        },
    ) { scaffoldPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(scaffoldPadding).platformPointerScroll(deckListState),
            state = deckListState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 96.dp),
        ) {
            syncMessage?.let { message ->
                item {
                    Text(
                        text = message,
                        modifier = Modifier.padding(bottom = 20.dp),
                        color = if (syncMessageIsError) KelmaColors.Bad else KelmaColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            storageFull?.let { item { KelmaStorageFullNotice(it, Modifier.padding(bottom = 16.dp)) } }
            if (decks.isNotEmpty()) item { MobileDeckHeader(decks, deckManagement) }
            items(rows, key = { it.deck.id }) { row ->
                MobileDeckRow(
                    deck = row.deck,
                    streak = deckStreaks[row.deck.id],
                    depth = row.depth,
                    hasChildren = row.hasChildren,
                    isCollapsed = row.isCollapsed,
                    onToggleCollapsed = { onDeckCollapsedChange(row.deck.id, !row.isCollapsed) },
                    onClick = { onOpenDeck(row.deck) },
                )
            }
            if (rows.isNotEmpty()) {
                item {
                    Text(
                        studiedSummary,
                        modifier = Modifier.fillMaxWidth().padding(top = 20.dp).testTag("deck-list-studied-today"),
                        color = KelmaColors.TextSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (decks.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (loading) {
                            CircularProgressIndicator(color = KelmaColors.Gold, strokeWidth = 2.dp)
                            Text(
                                "Loading decks…",
                                modifier = Modifier.padding(top = 12.dp),
                                color = KelmaColors.TextSecondary,
                            )
                        } else {
                            EmptyDeckList(emptyActions)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileToolbar(
    signedIn: Boolean,
    syncing: Boolean,
    canUndo: Boolean,
    onSignIn: () -> Unit,
    onSync: () -> Unit,
    onOpenAccount: () -> Unit,
    onUndo: () -> Unit,
    onImportFile: () -> Unit,
    onExportCollection: () -> Unit,
    onGetShared: () -> Unit,
    onHelp: () -> Unit,
) {
    var accountMenu by remember { mutableStateOf(false) }
    val onStats = LocalOpenStats.current
    val onWords = LocalOpenWords.current
    val onAssistant = LocalOpenAssistant.current
    MobileTopBar("Decks") {
        // Always there (greyed when there is nothing to undo), so the other actions never shift.
        val undoEnabled = canUndo && !syncing
        IconButton(onClick = onUndo, enabled = undoEnabled) {
            Icon(
                Icons.AutoMirrored.Rounded.Undo,
                contentDescription = "Undo last review",
                tint = if (undoEnabled) KelmaColors.BarIcon else KelmaColors.TextMuted,
            )
        }
        onAssistant?.let {
            IconButton(onClick = it) {
                Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = "Assistant", tint = KelmaColors.BarIcon)
            }
        }
        MobileSyncButton(syncing = syncing, onSync = if (signedIn) onSync else onSignIn)
        Box {
            IconButton(onClick = { accountMenu = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "Account", tint = KelmaColors.TextSecondary)
            }
            DropdownMenu(expanded = accountMenu, onDismissRequest = { accountMenu = false }) {
                DropdownMenuItem(
                    text = { Text("Stats") },
                    onClick = {
                        accountMenu = false
                        onStats()
                    },
                )
                onWords?.let { openWords ->
                    DropdownMenuItem(
                        text = { Text("Lemmas") },
                        modifier = Modifier.testTag("deck-list-words"),
                        onClick = {
                            accountMenu = false
                            openWords()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("Import File") },
                    onClick = {
                        accountMenu = false
                        onImportFile()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Export Collection") },
                    onClick = {
                        accountMenu = false
                        onExportCollection()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Get Shared") },
                    onClick = {
                        accountMenu = false
                        onGetShared()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Help") },
                    modifier = Modifier.testTag("deck-list-help"),
                    onClick = {
                        accountMenu = false
                        onHelp()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Account & privacy") },
                    onClick = {
                        accountMenu = false
                        onOpenAccount()
                    },
                )
            }
        }
    }
}

@Composable
private fun MobileDeckHeader(decks: List<DeckSummary>, deckManagement: DeckManagementActions) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The ⚙ sits over the rows' sync marks, and "Deck" over the deck names.
            Box(Modifier.width(DeckSyncBadgeSlotWidth), contentAlignment = Alignment.Center) {
                DeckGear(decks, deckManagement, desktop = false)
            }
            Text(
                "Deck",
                Modifier.weight(1f).padding(start = MobileDeckDisclosureWidth),
                color = KelmaColors.TextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            MobileColumnLabel("Done", MobileDeckStreakColumns.done, TextAlign.Center)
            MobileColumnLabel("Streak", MobileDeckStreakColumns.streak, TextAlign.Center)
            MobileColumnLabel("Today", MobileDeckTodayWidth, TextAlign.Center)
        }
        HorizontalDivider(color = KelmaColors.Hairline)
    }
}

@Composable
private fun MobileColumnLabel(text: String, width: Dp, alignment: TextAlign) {
    Text(
        text = text,
        modifier = Modifier.width(width),
        color = KelmaColors.TextMuted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = alignment,
    )
}
