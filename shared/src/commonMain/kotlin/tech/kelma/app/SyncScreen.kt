package tech.kelma.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The colours a sync part draws with, so desktop and phones share the layout and keep their own palettes. */
private class SyncPalette(desktop: Boolean) {
    val primary = if (desktop) KelmaDesktopColors.TextPrimary else KelmaColors.TextPrimary
    val secondary = if (desktop) KelmaDesktopColors.TextSecondary else KelmaColors.TextSecondary
    val muted = if (desktop) KelmaDesktopColors.TextMuted else KelmaColors.TextMuted
    val surface = if (desktop) KelmaDesktopColors.Surface else KelmaColors.Surface
    val border = if (desktop) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder
    val button = if (desktop) KelmaDesktopColors.Gold else KelmaColors.Gold
    val onButton = if (desktop) KelmaDesktopColors.Background else KelmaColors.Background
    val good = KelmaColors.Good
    val bad = KelmaColors.Bad
    val warning = KelmaColors.Hard
}

/**
 * Sync: where it stands in one card (up to date, syncing, failed, or off with why to turn it on), what each sync did
 * grouped by day, and the way out when something looks wrong.
 */
@Composable
internal fun SyncScreen(
    entries: List<SyncLogEntry>,
    signedIn: Boolean,
    syncing: Boolean,
    onDecks: () -> Unit,
    onAdd: () -> Unit,
    onBrowse: () -> Unit,
    onOptions: () -> Unit,
    onSync: () -> Unit,
    onClear: () -> Unit,
    onRedownloadCollection: () -> Unit = {},
    /** The signed-in account, shown under the status. */
    account: String? = null,
    nowMillis: Long = currentEpochMillis(),
) {
    var confirmingRedownload by remember { mutableStateOf(false) }
    val desktop = isDesktopApp
    val content: @Composable (Modifier) -> Unit = { modifier ->
        SyncContent(
            entries, signedIn, syncing, account, nowMillis, desktop, modifier,
            onSync, onClear, onRedownload = { confirmingRedownload = true },
        )
    }
    if (desktop) {
        Surface(Modifier.fillMaxSize(), color = KelmaDesktopColors.Background) {
            Column(Modifier.safeContentPadding()) {
                DesktopTopToolbar(onDecks, {}, onAdd, onBrowse, onOptions, syncing, "Sync")
                content(Modifier)
            }
        }
    } else {
        Scaffold(
            containerColor = KelmaColors.Background,
            topBar = { MobileTopBar("Sync") },
            bottomBar = {
                MobileBottomNavigation(MobileCollectionTab.Sync, onDecks, onBrowse, onAdd, onOptions, onSyncLog = {})
            },
        ) { padding -> content(Modifier.padding(padding)) }
    }
    if (confirmingRedownload) {
        RedownloadCollectionDialog(
            enabled = signedIn && !syncing,
            onDismiss = { confirmingRedownload = false },
            onConfirm = {
                confirmingRedownload = false
                onRedownloadCollection()
            },
        )
    }
}

@Composable
private fun SyncContent(
    entries: List<SyncLogEntry>,
    signedIn: Boolean,
    syncing: Boolean,
    account: String?,
    nowMillis: Long,
    desktop: Boolean,
    modifier: Modifier,
    onSync: () -> Unit,
    onClear: () -> Unit,
    onRedownload: () -> Unit,
) {
    val palette = SyncPalette(desktop)
    val status = syncStatus(entries, signedIn, syncing, nowMillis)
    // Up to 500 log lines: a lazy list, so a sync's live progress doesn't recompose all of them.
    val days = remember(entries, nowMillis) { entries.groupBy { browseDayLabel(it.occurredAtMillis, nowMillis) } }
    val listState = rememberLazyListState()
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 820.dp).fillMaxSize().platformPointerScroll(listState),
            state = listState,
            contentPadding = if (desktop) PaddingValues(40.dp, 24.dp) else PaddingValues(16.dp, 12.dp),
        ) {
            item(key = "status") { StatusCard(status, account.takeIf { signedIn }, syncing, palette, desktop, onSync) }
            item(key = "activity") { ActivityHeader(entries.isNotEmpty() && !syncing, palette, onClear) }
            if (entries.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Nothing yet. Each sync lists what it sent and received here.",
                        Modifier.padding(vertical = 12.dp),
                        color = palette.muted,
                        fontSize = 14.sp,
                    )
                }
            }
            days.forEach { (day, dayEntries) ->
                item(key = "day-$day") {
                    Text(
                        day,
                        Modifier.padding(top = 14.dp, bottom = 4.dp),
                        color = palette.muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                items(dayEntries, key = SyncLogEntry::id) { ActivityRow(it, palette) }
            }
            if (signedIn) item(key = "troubleshooting") { Troubleshooting(syncing, palette, onRedownload) }
        }
    }
}

@Composable
private fun StatusCard(
    status: SyncStatus,
    account: String?,
    syncing: Boolean,
    palette: SyncPalette,
    desktop: Boolean,
    onSync: () -> Unit,
) {
    val (icon, tint) = when (status.state) {
        SyncState.UpToDate -> Icons.Rounded.CloudDone to palette.good
        SyncState.Syncing -> Icons.Rounded.CloudSync to palette.primary
        SyncState.Failed -> Icons.Rounded.ErrorOutline to palette.bad
        SyncState.Off -> Icons.Rounded.CloudOff to palette.muted
        SyncState.Ready -> Icons.Rounded.Sync to palette.primary
    }
    Surface(
        Modifier.fillMaxWidth().testTag("sync-status"),
        color = palette.surface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column(Modifier.padding(if (desktop) 24.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).background(tint.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { StatusIcon(icon, tint, spinning = syncing) }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(status.headline, color = palette.primary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(status.detail, color = palette.secondary, fontSize = 14.sp, maxLines = 3)
                    account?.let { Text(it, Modifier.padding(top = 2.dp), color = palette.muted, fontSize = 13.sp) }
                }
                if (desktop) SyncButton(status, syncing, palette, onSync, Modifier.padding(start = 16.dp))
            }
            if (status.state == SyncState.Off) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Study on any device: your phone, your computer and the web stay in step",
                        "A safe copy of your collection, ready if a device is lost",
                        "The Kelma add-on for Anki and kelma.tech see the same cards",
                    ).forEach { Benefit(it, palette) }
                }
            }
            if (!desktop) SyncButton(status, syncing, palette, onSync, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun StatusIcon(icon: ImageVector, tint: Color, spinning: Boolean) {
    val angle = if (spinning) {
        rememberInfiniteTransition(label = "sync").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1_400, easing = LinearEasing), RepeatMode.Restart),
            label = "sync-turn",
        ).value
    } else {
        0f
    }
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp).rotate(angle))
}

@Composable
private fun SyncButton(
    status: SyncStatus,
    syncing: Boolean,
    palette: SyncPalette,
    onSync: () -> Unit,
    modifier: Modifier,
) {
    Button(
        onClick = onSync,
        enabled = !syncing,
        modifier = modifier.height(44.dp).widthIn(min = 132.dp).testTag("sync-now"),
        colors = ButtonDefaults.buttonColors(containerColor = palette.button, contentColor = palette.onButton),
        shape = RoundedCornerShape(22.dp),
    ) {
        Text(
            when {
                syncing -> "Syncing…"
                status.state == SyncState.Off -> "Sign in to sync"
                else -> "Sync now"
            },
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun Benefit(text: String, palette: SyncPalette) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.CheckCircle, null, tint = palette.good, modifier = Modifier.padding(top = 1.dp).size(17.dp))
        Text(text, Modifier.padding(start = 10.dp), color = palette.secondary, fontSize = 14.sp)
    }
}

/** The activity's title, what it lists, and Clear. */
@Composable
private fun ActivityHeader(canClear: Boolean, palette: SyncPalette, onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Activity", color = palette.primary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("What each sync sent and received, newest first", color = palette.muted, fontSize = 12.sp)
        }
        TextButton(onClick = onClear, enabled = canClear) {
            Text("Clear", color = if (canClear) palette.secondary else palette.muted)
        }
    }
}

@Composable
private fun ActivityRow(entry: SyncLogEntry, palette: SyncPalette) {
    val color = when (entry.level) {
        SyncLogLevel.Success -> palette.good
        SyncLogLevel.Warning -> palette.warning
        SyncLogLevel.Error -> palette.bad
        SyncLogLevel.Info -> palette.muted
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(
            clockTime(entry.occurredAtMillis),
            Modifier.width(72.dp),
            color = palette.muted,
            fontSize = 12.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        Box(Modifier.padding(top = 5.dp, end = 10.dp).size(7.dp).background(color, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(
                entry.message,
                color = if (entry.level == SyncLogLevel.Error) palette.bad else palette.primary,
                fontSize = 13.sp,
            )
            Text(syncPhaseLabel(entry.phase), color = palette.muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun Troubleshooting(syncing: Boolean, palette: SyncPalette, onRedownload: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Something looks wrong?",
                color = palette.secondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Fetch your collection again from your account. Reviews and edits not yet synced are kept.",
                color = palette.muted,
                fontSize = 12.sp,
            )
        }
        TextButton(onClick = onRedownload, enabled = !syncing) {
            Text("Redownload collection", color = if (syncing) palette.muted else palette.bad)
        }
    }
}

@Composable
private fun RedownloadCollectionDialog(enabled: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = KelmaColors.SurfaceElevated,
        title = { Text("Redownload collection?", color = KelmaColors.TextPrimary) },
        text = {
            Text(
                "Downloaded cards, records, and media will be removed from this device and fetched again. " +
                    "Pending local reviews and edits are preserved.",
                color = KelmaColors.TextSecondary,
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = enabled) {
                Text("Confirm redownload", color = KelmaColors.Bad)
            }
        },
    )
}
