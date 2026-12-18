package tech.kelma.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The deck list reads like Anki's: regular-weight 15 sp names, compact rows, narrow counts.
private val DesktopDeckRowHeight = 32.dp
private val DesktopRowInset = 8.dp
private val DesktopDeckProgressGap = 18.dp

// Wide enough for the deck's name beside All Cards, Done, Streak and Today.
private val DeckListPanelWidth = 640.dp
// From the sync marks to a top-level deck's name: the subdeck arrow, then 4 dp.
private val DesktopNameInset = 28.dp

@Composable
fun DesktopDeckListScreen(
    decks: List<DeckSummary>,
    loading: Boolean = false,
    signedIn: Boolean,
    syncing: Boolean,
    syncMessage: String?,
    syncMessageIsError: Boolean,
    storageFull: KelmaStorageFull? = null,
    summary: String,
    localCardCount: Int,
    syncSummary: KelmaSyncSummaryState = KelmaSyncSummaryState.Loading,
    canUndo: Boolean,
    collapsedDeckIds: Set<String> = emptySet(),
    onDeckCollapsedChange: (String, Boolean) -> Unit = { _, _ -> },
    onUndo: () -> Unit,
    onAdd: () -> Unit,
    onCreateDeck: suspend (String) -> String?,
    deckManagement: DeckManagementActions,
    onBrowse: () -> Unit = {},
    onOptions: () -> Unit = {},
    onImportFile: () -> Unit = {},
    onExportCollection: () -> Unit = {},
    onGetShared: () -> Unit = {},
    onOpenDeck: (DeckSummary) -> Unit,
    onSignIn: () -> Unit,
    onSync: () -> Unit,
    onSyncNow: () -> Unit = onSync,
    onAccount: () -> Unit = {},
    onHelp: () -> Unit = {},
    onTryStarterDeck: (() -> Unit)? = null,
    deckStreaks: Map<String, ReviewStreak> = emptyMap(),
) {
    val syncAction = if (signedIn) onSync else onSignIn
    val rows = remember(decks, collapsedDeckIds) { deckListRows(decks, collapsedDeckIds) }
    val panelHeight = (70 + rows.size.coerceAtMost(8) * 48).coerceIn(if (decks.isEmpty()) 190 else 166, 440).dp
    var showCreateDeck by remember { mutableStateOf(false) }
    Surface(modifier = Modifier.fillMaxSize(), color = KelmaDesktopColors.Background) {
        Column(modifier = Modifier.safeContentPadding()) {
            DesktopTopToolbar(
                onDecks = {},
                onSync = syncAction,
                onAdd = onAdd,
                onBrowse = onBrowse,
                onOptions = onOptions,
                syncing = syncing,
                activeItem = "Decks",
            )
            Box(
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 10.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The deck list's part of the screen; the study summary and the buttons stay at the bottom.
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        DesktopSyncSummary(
                            signedIn = signedIn,
                            summary = syncSummary,
                            localCards = localCardCount,
                            message = syncMessage,
                            isError = syncMessageIsError,
                        )
                        storageFull?.let {
                            KelmaStorageFullNotice(it, Modifier.width(DeckListPanelWidth).padding(bottom = 4.dp))
                        }
                        if (decks.isNotEmpty()) {
                            KelmaTip(Tip.DeckGear, Modifier.width(DeckListPanelWidth).padding(bottom = 8.dp))
                        }
                        Spacer(Modifier.height(2.dp))
                        // Its natural height, but no more than the room left: a tip or a notice above shortens
                        // the list instead of pushing the study summary and the buttons out of the window.
                        Surface(
                            modifier = Modifier
                                .width(DeckListPanelWidth)
                                .heightIn(max = panelHeight)
                                .weight(1f, fill = false)
                                .kelmaPanel(),
                            color = kelmaFill(KelmaDesktopColors.Surface),
                            shape = kelmaRounded(18.dp),
                            border = if (kelmaLook) null else BorderStroke(1.dp, KelmaDesktopColors.Border),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
                                DesktopTableHeader(decks, deckManagement)
                                HorizontalDivider(color = KelmaDesktopColors.Border)
                                if (decks.isEmpty()) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        if (loading) {
                                            Text(
                                                "Loading decks…",
                                                color = KelmaDesktopColors.TextMuted,
                                                fontSize = 14.sp,
                                            )
                                        } else {
                                            EmptyDeckList(
                                                EmptyDeckListActions(
                                                    onImportFile,
                                                    onCreate = { showCreateDeck = true },
                                                    onTryStarterDeck,
                                                ),
                                            )
                                        }
                                    }
                                } else {
                                    LazyColumn(modifier = Modifier.weight(1f)) {
                                        items(rows, key = { it.deck.id }) { row ->
                                            val deck = row.deck
                                            DesktopDeckRow(
                                                deck = deck,
                                                streak = deckStreaks[deck.id],
                                                depth = row.depth,
                                                hasChildren = row.hasChildren,
                                                isCollapsed = row.isCollapsed,
                                                onToggleCollapsed = {
                                                    onDeckCollapsedChange(deck.id, !row.isCollapsed)
                                                },
                                                onOpenDeck = onOpenDeck,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        text = summary.takeIf { decks.isNotEmpty() }.orEmpty(),
                        modifier = Modifier.padding(bottom = 20.dp).testTag("deck-list-studied-today"),
                        color = KelmaDesktopColors.TextPrimary,
                        fontSize = 14.sp,
                    )
                    Row(
                        modifier = Modifier.padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        DesktopUtilityButton("Undo", enabled = canUndo, onClick = onUndo)
                        DesktopSyncUtilityButton(
                            syncing = syncing,
                            onClick = if (signedIn) onSyncNow else onSignIn,
                        )
                        DesktopUtilityButton("Account…", onClick = onAccount)
                        DesktopUtilityButton("Get Shared", onClick = onGetShared)
                        DesktopUtilityButton("Create Deck", onClick = { showCreateDeck = true })
                        DesktopUtilityButton("Import File", onClick = onImportFile)
                        DesktopUtilityButton("Export", onClick = onExportCollection)
                        DesktopUtilityButton("Help", Modifier.testTag("deck-list-help"), onClick = onHelp)
                    }
                }
            }
        }
    }
    if (showCreateDeck) {
        CreateDeckDialog(
            existingDeckNames = decks.map(DeckSummary::name).toSet(),
            onCreate = onCreateDeck,
            onDismiss = { showCreateDeck = false },
        )
    }
}

@Composable
private fun DesktopSyncUtilityButton(syncing: Boolean, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val color by animateColorAsState(
        if (hovered && !syncing) KelmaDesktopColors.TextMuted else KelmaDesktopColors.UtilityButton,
    )
    Surface(
        modifier = Modifier
            .height(28.dp)
            .kelmaSecondaryBevel(hovered && !syncing)
            .hoverable(interactions)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactions, indication = null) {
                if (!syncing) onClick()
            },
        color = kelmaFill(color),
        shape = kelmaRounded(15.dp),
        border = if (kelmaLook) null else BorderStroke(1.dp, KelmaDesktopColors.Border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.Sync,
                contentDescription = "Sync now",
                modifier = Modifier.size(15.dp),
                tint = KelmaDesktopColors.TextPrimary,
            )
            Text(if (syncing) "Syncing…" else "Sync", color = KelmaDesktopColors.TextPrimary, fontSize = 12.sp)
            Text("Ctrl/Cmd+S", color = KelmaDesktopColors.TextSecondary, fontSize = 10.sp)
        }
    }
}

@Composable
private fun DesktopSyncSummary(
    signedIn: Boolean,
    summary: KelmaSyncSummaryState,
    localCards: Int,
    message: String?,
    isError: Boolean,
) {
    val text = when {
        message != null -> message
        signedIn -> kelmaSyncSummaryLine(summary)
        localCards > 0 -> "$localCards local ${if (localCards == 1) "card" else "cards"} · Sync is optional"
        else -> "KelmaSync: click Sync to sign in"
    }
    Text(
        text = text,
        modifier = Modifier.height(32.dp).padding(top = 4.dp),
        // Green is for the one action; the Kelma scheme's status line is muted ink.
        color = if (isError) KelmaColors.Bad else if (kelmaLook) KelmaDesktopColors.TextSecondary else KelmaDesktopColors.Accent,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun DesktopTableHeader(decks: List<DeckSummary>, deckManagement: DeckManagementActions) {
    Row(
        modifier = Modifier.fillMaxWidth().height(36.dp).padding(horizontal = DesktopRowInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The ⚙ sits over the rows' sync marks, and "Deck" over the deck names.
        Box(Modifier.width(DeckSyncBadgeSlotWidth), contentAlignment = Alignment.Center) {
            DeckGear(decks, deckManagement, desktop = true)
        }
        TableLabel("Deck", Modifier.weight(1f).padding(start = DesktopNameInset), TextAlign.Start)
        TableLabel("All Cards", Modifier.width(DesktopDeckCardsWidth), TextAlign.Start)
        Spacer(Modifier.width(DesktopDeckProgressGap))
        TableLabel("Done", Modifier.width(DesktopDeckStreakColumns.done), TextAlign.Center)
        TableLabel("Streak", Modifier.width(DesktopDeckStreakColumns.streak), TextAlign.Center)
        TableLabel("Today", Modifier.width(DesktopDeckTodayWidth), TextAlign.Center)
    }
}

@Composable
private fun TableLabel(text: String, modifier: Modifier, alignment: TextAlign) {
    Text(
        text = text,
        modifier = modifier,
        color = KelmaDesktopColors.TextPrimary,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = alignment,
    )
}

@Composable
private fun DesktopDeckRow(
    deck: DeckSummary,
    streak: ReviewStreak?,
    depth: Int,
    hasChildren: Boolean,
    isCollapsed: Boolean,
    onToggleCollapsed: () -> Unit,
    onOpenDeck: (DeckSummary) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val background by animateColorAsState(
        if (hovered) KelmaDesktopColors.SurfaceHigh else Color.Transparent,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(DesktopDeckRowHeight)
            .background(background, kelmaRounded(7.dp))
            .hoverable(interactions)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactions, indication = null) { onOpenDeck(deck) }
            .padding(horizontal = DesktopRowInset)
            .testTag("deck-row-${deck.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The sync marks form one column; the subdeck arrow and indent sit with the name.
        DeckSyncBadgeSlot(deck.pendingChanges)
        Spacer(Modifier.width((depth * 16).dp))
        Box(modifier = Modifier.width(DesktopNameInset - 4.dp), contentAlignment = Alignment.Center) {
            if (hasChildren) {
                DesktopIconButton(
                    icon = if (isCollapsed) {
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight
                    } else {
                        Icons.Rounded.KeyboardArrowDown
                    },
                    contentDescription = if (isCollapsed) {
                        "Expand deck ${deck.name}"
                    } else {
                        "Collapse deck ${deck.name}"
                    },
                    onClick = onToggleCollapsed,
                )
            }
        }
        Text(
            text = deck.name.substringAfterLast("::"),
            modifier = Modifier.weight(1f).padding(start = 4.dp),
            color = KelmaDesktopColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        DeckCardsBar(deck, DesktopDeckRowHeight)
        Spacer(Modifier.width(DesktopDeckProgressGap))
        Box(Modifier.width(DesktopDeckStreakColumns.done), contentAlignment = Alignment.Center) {
            DeckDayDone(streak, desktop = true, deckId = deck.id)
        }
        Box(Modifier.width(DesktopDeckStreakColumns.streak), contentAlignment = Alignment.Center) {
            DeckStreakMark(streak, desktop = true, deckId = deck.id)
        }
        DeckTodayCount(deck, desktop = true, DesktopDeckTodayWidth, DesktopDeckRowHeight)
    }
}
