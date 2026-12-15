package tech.kelma.app.words

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

@Composable
internal actual fun rememberNetDatabaseOpener(): (String) -> SqlDriver {
    val context = LocalContext.current.applicationContext
    // (A full path is opened where it is; the file's user_version is the schema's, so nothing is created.)
    return remember(context) { { path: String -> AndroidSqliteDriver(NetFileSchema, context, path) } }
}
