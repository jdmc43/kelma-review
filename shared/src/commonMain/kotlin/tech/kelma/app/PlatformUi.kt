package tech.kelma.app

import androidx.compose.runtime.Composable

expect val isDesktopApp: Boolean

/**
 * Whether the app may link to a server's plans page ("Plans"). Only on desktop: the phone and tablet
 * apps come from the App Store and Google Play, which don't allow pointing to purchases made elsewhere,
 * so there a plan limit is stated in plain words.
 */
internal val linksToPlans: Boolean get() = isDesktopApp

/** Opens the platform save UI and writes a UTF-8 Kelma deck export. Returns false when cancelled. */
expect fun saveDeckExportFile(suggestedName: String, content: String): Boolean

/** The app's version and its updates, in the account dialog's About section (desktop only; stores update the phone apps). */
@Composable
expect fun PlatformAppVersionSection(onOpenUri: (String) -> Unit)

/** The system Back gesture or button (Android). Desktop and iOS have none, so it does nothing there. */
@Composable
expect fun SystemBackHandler(enabled: Boolean, onBack: () -> Unit)
