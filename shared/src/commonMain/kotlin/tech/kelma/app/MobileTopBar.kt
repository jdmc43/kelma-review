package tech.kelma.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The colours of a phone top bar; screens with their own palette (assistant, note types) pass theirs. */
internal data class MobileTopBarColors(
    val background: Color = KelmaColors.Background,
    val title: Color = KelmaColors.TextPrimary,
    val divider: Color = KelmaColors.Hairline,
)

/**
 * The top bar of every phone screen: an optional back button, the screen's title, its actions, a hairline. One
 * height, title style and inset everywhere, so moving between tabs never moves the title or the content below it.
 */
@Composable
internal fun MobileTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    backDescription: String = "Back",
    backTestTag: String? = null,
    colors: MobileTopBarColors = MobileTopBarColors(),
    actions: @Composable RowScope.() -> Unit = {},
) {
    Surface(modifier.statusBarsPadding(), color = colors.background) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(MobileTopBarHeight)
                    .padding(start = if (onBack == null) 20.dp else 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                onBack?.let { back ->
                    IconButton(onClick = back, modifier = backTestTag?.let { Modifier.testTag(it) } ?: Modifier) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = backDescription, tint = colors.title)
                    }
                }
                Text(
                    title,
                    Modifier.weight(1f),
                    color = colors.title,
                    // The Kelma scheme's titles are the sites' headings: bold, no tightened tracking.
                    style = if (kelmaLook) KelmaTopBarTitleStyle else MobileTopBarTitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                actions()
            }
            HorizontalDivider(color = colors.divider)
        }
    }
}

/** Sync now, as every phone top bar shows it: the sync icon, or a spinner while a sync runs. */
@Composable
internal fun MobileSyncButton(syncing: Boolean, onSync: () -> Unit, enabled: Boolean = !syncing) {
    IconButton(onClick = onSync, enabled = enabled) {
        if (syncing) {
            CircularProgressIndicator(Modifier.size(22.dp), color = KelmaColors.Gold, strokeWidth = 2.dp)
        } else {
            Icon(Icons.Rounded.Sync, contentDescription = "Sync now", tint = KelmaColors.GoldSoft)
        }
    }
}

internal val MobileTopBarHeight = 56.dp

private val MobileTopBarTitleStyle = TextStyle(
    fontSize = 22.sp,
    lineHeight = 28.sp,
    fontWeight = FontWeight.ExtraBold,
    letterSpacing = (-0.3).sp,
)

private val KelmaTopBarTitleStyle = TextStyle(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
