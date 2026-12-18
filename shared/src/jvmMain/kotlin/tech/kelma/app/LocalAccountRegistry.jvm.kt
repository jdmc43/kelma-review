package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.io.File
import org.jetbrains.skiko.SystemTheme
import org.jetbrains.skiko.currentSystemTheme

@Composable
internal actual fun rememberLocalAccountRegistryStorage(): LocalAccountRegistryStorage = remember {
    JvmLocalAccountRegistryStorage(desktopDataDirectory())
}

private class JvmLocalAccountRegistryStorage(directory: File) : LocalAccountRegistryStorage {
    private val file = File(directory, "accounts.json")

    override fun read(): String? = file.takeIf(File::isFile)?.readText()

    override fun write(value: String) {
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, ".${file.name}.${System.nanoTime()}.tmp")
        temporary.writeText(value)
        try {
            replaceFileWithRetry(temporary.toPath(), file.toPath())
        } finally {
            temporary.delete()
        }
    }
}

/**
 * Desktop startup: applies this device's stored colour scheme before any window or card
 * viewer exists, and returns its background for the native window layer.
 */
fun applyStoredDesktopColorScheme(): java.awt.Color {
    val scheme = runCatching {
        LocalAccountRegistry(JvmLocalAccountRegistryStorage(desktopDataDirectory())).colorScheme()
    }.getOrDefault(KelmaColorScheme.Default)
    KelmaColorSchemeState.current = scheme
    if (scheme == KelmaColorScheme.Kelma) followSystemAppearance()
    val background = desktopPalette(scheme).background
    return java.awt.Color(background.red, background.green, background.blue)
}

/**
 * The Kelma scheme is light or dark with the system. The launch arguments give macOS's title bar, menus and dialogs
 * the dark appearance (every other scheme is dark); with Kelma they follow the system instead, set here before the
 * first window. Its first colours come from the system too, so a light Mac doesn't open dark for a frame.
 */
private fun followSystemAppearance() {
    System.setProperty("apple.awt.application.appearance", "system")
    runCatching { currentSystemTheme }
        .onSuccess { KelmaColorSchemeState.systemDark = it != SystemTheme.LIGHT }
}
