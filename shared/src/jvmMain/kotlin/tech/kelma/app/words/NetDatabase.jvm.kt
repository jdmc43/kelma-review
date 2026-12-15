package tech.kelma.app.words

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.util.Properties

@Composable
internal actual fun rememberNetDatabaseOpener(): (String) -> SqlDriver = remember { ::openNetDatabase }

/** A net's file, read only (sqlite-jdbc's open_mode: SQLITE_OPEN_READONLY). */
internal fun openNetDatabase(path: String): SqlDriver =
    JdbcSqliteDriver("jdbc:sqlite:$path", Properties().apply { setProperty("open_mode", "1") })
