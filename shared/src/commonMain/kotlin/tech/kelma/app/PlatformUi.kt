package tech.kelma.app

import androidx.compose.runtime.Composable

expect val isDesktopApp: Boolean

/** Opens the platform save UI and writes a UTF-8 Kelma deck export. Returns false when cancelled. */
expect fun saveDeckExportFile(suggestedName: String, content: String): Boolean

/** The app's version and its updates, in the account dialog's About section (desktop only; stores update the phone apps). */
@Composable
expect fun PlatformAppVersionSection(onOpenUri: (String) -> Unit)
