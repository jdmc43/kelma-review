package tech.kelma.app

import androidx.compose.runtime.Composable

actual val isDesktopApp: Boolean = false

actual fun saveDeckExportFile(suggestedName: String, content: String): Boolean = false

@Composable
actual fun PlatformAppVersionSection(onOpenUri: (String) -> Unit) = Unit

@Composable
actual fun SystemBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
