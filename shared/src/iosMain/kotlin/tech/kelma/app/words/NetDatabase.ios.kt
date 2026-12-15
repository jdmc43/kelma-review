package tech.kelma.app.words

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.sqliter.JournalMode

@Composable
internal actual fun rememberNetDatabaseOpener(): (String) -> SqlDriver = remember {
    { path: String ->
        NativeSqliteDriver(
            schema = NetFileSchema,
            name = path.substringAfterLast('/'),
            onConfiguration = { configuration ->
                configuration.copy(
                    // Read as written: no write-ahead log beside the cached file.
                    journalMode = JournalMode.DELETE,
                    extendedConfig = configuration.extendedConfig.copy(basePath = path.substringBeforeLast('/')),
                )
            },
        )
    }
}
