package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun StatsScreen(
    /** Null while the account's statistics are still loading: the screen waits rather than showing zeros. */
    stats: StudyStats?,
    syncing: Boolean,
    onDecks: () -> Unit,
    onAdd: () -> Unit,
    onBrowse: () -> Unit,
    onOptions: () -> Unit,
    onSync: () -> Unit,
    deckNames: List<String> = emptyList(),
    loadDeckStats: suspend (String) -> StudyStats = { stats ?: StudyStats() },
    /** Saves the progress card as a picture (PNG) under the given name; returns an error, or null. */
    onSaveImage: (suspend (String, ByteArray) -> String?)? = null,
) {
    val pickerOptions = remember(deckNames) { deckPickerOptions(deckNames) }
    val pickerDeckNames = remember(pickerOptions) { pickerOptions.map(DeckPickerOption::name) }
    var selectedDeck by remember { mutableStateOf<String?>(null) }
    var displayedStats by remember(stats) { mutableStateOf<StudyStats?>(stats) }
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pickerDeckNames) {
        if (selectedDeck !in pickerDeckNames) selectedDeck = null
    }
    LaunchedEffect(stats, selectedDeck) {
        val deckName = selectedDeck
        if (deckName == null) {
            displayedStats = stats
            loading = false
            loadError = null
        } else {
            loading = true
            loadError = null
            try {
                displayedStats = withContext(Dispatchers.Default) { loadDeckStats(deckName) }
                loading = false
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                loadError = exception.message ?: "Could not load deck statistics"
                loading = false
            }
        }
    }

    val view = StatsView(
        stats = displayedStats,
        deckOptions = pickerOptions,
        selectedDeck = selectedDeck,
        loading = loading,
        loadError = loadError,
        onSelectDeck = { selectedDeck = it },
        onSaveImage = onSaveImage,
    )
    if (isDesktopApp) {
        Surface(Modifier.fillMaxSize(), color = KelmaDesktopColors.Background) {
            Column(Modifier.safeContentPadding()) {
                DesktopTopToolbar(onDecks, onSync, onAdd, onBrowse, onOptions, syncing, "Stats")
                StatsContent(view, desktop = true)
            }
        }
    } else {
        Scaffold(
            containerColor = KelmaColors.Background,
            topBar = { MobileTopBar("Stats") },
            bottomBar = { MobileBottomNavigation(null, onDecks, onBrowse, onAdd, onOptions, onSync) },
        ) { padding -> StatsContent(view, desktop = false, Modifier.padding(padding)) }
    }
}

/** What the stats screen shows and what it can do, for both layouts. */
private class StatsView(
    val stats: StudyStats?,
    val deckOptions: List<DeckPickerOption>,
    val selectedDeck: String?,
    val loading: Boolean,
    val loadError: String?,
    val onSelectDeck: (String?) -> Unit,
    val onSaveImage: (suspend (String, ByteArray) -> String?)?,
)

@Composable
private fun StatsContent(view: StatsView, desktop: Boolean, modifier: Modifier = Modifier) {
    val colors = StatsColors(
        primary = if (desktop) KelmaDesktopColors.TextPrimary else KelmaColors.TextPrimary,
        secondary = if (desktop) KelmaDesktopColors.TextSecondary else KelmaColors.TextSecondary,
        surface = if (desktop) KelmaDesktopColors.Surface else KelmaColors.Surface,
        border = if (desktop) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder,
        accent = if (desktop) KelmaDesktopColors.Accent else KelmaColors.Good,
    )
    val stats = view.stats
    val capture = rememberPictureCapture()
    val scope = rememberCoroutineScope()
    var shareMessage by remember { mutableStateOf<String?>(null) }
    val date = stats?.daily?.lastOrNull()?.epochDay?.let(::formatStudyDate).orEmpty()
    val share: (() -> Unit)? = view.onSaveImage?.takeIf { stats != null }?.let { save ->
        {
            scope.launch {
                shareMessage = try {
                    val name = "Kelma progress ${date.replace(",", "")}.png"
                    save(name, capture.png()) ?: "Saved “$name”. Share it anywhere."
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    exception.message ?: "Could not save the picture"
                }
            }
        }
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 1000.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (desktop) 40.dp else 16.dp, vertical = if (desktop) 24.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatsHeader(view, desktop, colors, share, shareMessage)
            if (view.loading || stats == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().testTag("stats-loading"), color = colors.accent)
            }
            view.loadError?.let { Text(it, color = KelmaColors.Bad, fontSize = 12.sp) }
            // Nothing to show yet: no tiles of zeros or an empty heatmap that would then change into the real ones.
            if (stats == null) return@Column
            StatsHeroCard(stats, view.selectedDeck ?: "All decks", date, colors, desktop, capture.modifier)
            StudyHeatmapCard(stats.graphs, stats.streak.best, desktop, colors)
            if (desktop) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MonthCard(stats.daily, colors, Modifier.weight(1f))
                    CardsMixCard(stats, colors, desktop = true, Modifier.weight(1f))
                }
            } else {
                MonthCard(stats.daily, colors, Modifier)
                CardsMixCard(stats, colors, desktop = false, Modifier)
            }
            StudyGraphCards(stats.graphs, colors, columns = if (desktop) 2 else 1)
        }
    }
}

/** The page's title, the deck it shows, today in one line, and the way to share the progress card. */
@Composable
private fun StatsHeader(
    view: StatsView,
    desktop: Boolean,
    colors: StatsColors,
    share: (() -> Unit)?,
    message: String?,
) {
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (desktop) {
                Text("Your progress", color = colors.primary, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                StatsDeckPicker(view, colors)
            } else {
                MobileDeckFilterPicker(view.deckOptions, view.selectedDeck, "stats", view.onSelectDeck)
            }
            view.stats?.let { Text(statsTodayLine(it), color = colors.secondary, fontSize = 14.sp) }
            message?.let { Text(it, color = colors.accent, fontSize = 13.sp) }
        }
        share?.let { ShareButton(it, colors, Modifier.padding(start = 12.dp, top = if (desktop) 6.dp else 22.dp)) }
    }
}

@Composable
private fun ShareButton(onClick: () -> Unit, colors: StatsColors, modifier: Modifier) {
    Surface(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(19.dp))
            .clickable(onClick = onClick)
            .testTag("stats-share"),
        color = colors.surface,
        shape = RoundedCornerShape(19.dp),
        border = BorderStroke(1.dp, colors.border),
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.IosShare, null, tint = colors.primary, modifier = Modifier.size(17.dp))
            Text(
                "Share",
                Modifier.padding(start = 7.dp),
                color = colors.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** "All decks ▾" under the title: the decks to narrow the stats to, sub-decks indented. */
@Composable
private fun StatsDeckPicker(view: StatsView, colors: StatsColors) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = true }
                .padding(vertical = 2.dp)
                .testTag("stats-deck-picker"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                view.selectedDeck ?: "All decks",
                color = colors.primary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Rounded.ExpandMore, contentDescription = "Choose statistics deck", tint = colors.secondary)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("All decks") }, onClick = { expanded = false; view.onSelectDeck(null) })
            view.deckOptions.map(DeckPickerOption::name).forEach { name ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.width((deckHierarchyNames(name).lastIndex * 12).dp))
                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    modifier = Modifier.testTag("stats-deck-$name"),
                    onClick = { expanded = false; view.onSelectDeck(name) },
                )
            }
        }
    }
}

@Composable
internal fun DailyReviewChart(days: List<DailyStudyStats>, color: Color) {
    val maximum = days.maxOfOrNull(DailyStudyStats::reviews)?.coerceAtLeast(1) ?: 1
    Canvas(Modifier.fillMaxWidth().height(120.dp).testTag("stats-daily-chart")) {
        val slot = size.width / days.size.coerceAtLeast(1)
        days.forEachIndexed { index, day ->
            if (day.reviews <= 0) return@forEachIndexed
            val height = size.height * day.reviews / maximum
            drawLine(
                color = color,
                start = Offset(slot * (index + 0.5f), size.height),
                end = Offset(slot * (index + 0.5f), size.height - height),
                strokeWidth = (slot * 0.62f).coerceAtLeast(2f),
                cap = StrokeCap.Round,
            )
        }
    }
}
