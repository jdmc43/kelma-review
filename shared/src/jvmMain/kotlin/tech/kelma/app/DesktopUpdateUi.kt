package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A small card at the top of the window when a newer version is published. */
@Composable
fun DesktopUpdateBanner(onOpenUri: (String) -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(Unit) { DesktopUpdater.start() }
    val state by DesktopUpdater.state.collectAsState()
    val dismissed by DesktopUpdater.dismissedVersion.collectAsState()
    val release = when (val current = state) {
        is DesktopUpdateState.Available -> current.release
        is DesktopUpdateState.Downloading -> current.release
        is DesktopUpdateState.Installing -> current.release
        is DesktopUpdateState.Failed -> current.release
        else -> null
    } ?: return
    if (state is DesktopUpdateState.Available && dismissed == release.version) return
    KelmaTheme {
        Box(modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.TopCenter) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
                modifier = Modifier.widthIn(max = 520.dp).testTag("desktop-update-banner"),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    UpdateStateContent(state, onOpenUri, inBanner = true)
                }
            }
        }
    }
}

/** "Version 1.0.28 · Check for updates" in the account dialog's About section. */
@Composable
fun DesktopVersionSection(onOpenUri: (String) -> Unit) {
    val state by DesktopUpdater.state.collectAsState()
    Text(
        text = "Version ${DesktopUpdater.currentVersion ?: "development build"}" +
            (DesktopUpdater.installKind?.let { " · ${it.label}" } ?: ""),
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 13.sp,
        modifier = Modifier.testTag("desktop-version"),
    )
    Spacer(Modifier.height(4.dp))
    UpdateStateContent(state, onOpenUri, inBanner = false)
}

@Composable
private fun UpdateStateContent(state: DesktopUpdateState, onOpenUri: (String) -> Unit, inBanner: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (state) {
        is DesktopUpdateState.Unsupported -> Text(state.reason, color = muted, fontSize = 12.sp)
        DesktopUpdateState.Idle -> CheckButton()
        DesktopUpdateState.Checking -> Text("Checking for updates…", color = muted, fontSize = 12.sp)
        is DesktopUpdateState.UpToDate -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Kelma Review is up to date.", color = muted, fontSize = 12.sp, modifier = Modifier.testTag("desktop-update-current"))
            CheckButton()
        }
        is DesktopUpdateState.Available -> {
            Text(
                "Kelma Review ${state.release.version} is available.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("desktop-update-available"),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { DesktopUpdater.install(state.release) }, modifier = Modifier.testTag("desktop-update-install")) {
                    Text("Update now")
                }
                if (inBanner) {
                    TextButton(onClick = { DesktopUpdater.dismissedVersion.value = state.release.version }) { Text("Later") }
                }
            }
        }
        is DesktopUpdateState.Downloading -> {
            Text("Downloading Kelma Review ${state.release.version}…", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth())
        }
        is DesktopUpdateState.Installing -> Text(state.message, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
        is DesktopUpdateState.Failed -> {
            Text(state.message, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onOpenUri(DesktopDownloadPageUrl) }) { Text("Open kelma.tech") }
                CheckButton()
            }
        }
    }
}

@Composable
private fun CheckButton() {
    TextButton(onClick = DesktopUpdater::checkNow, modifier = Modifier.testTag("desktop-update-check")) { Text("Check for updates") }
}
