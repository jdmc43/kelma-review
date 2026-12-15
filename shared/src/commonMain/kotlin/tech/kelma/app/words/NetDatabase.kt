package tech.kelma.app.words

import androidx.compose.runtime.Composable
import app.cash.sqldelight.db.AfterVersion
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema

/**
 * Opens a lexicon net's SQLite file where it is kept (the media cache's path) for [SqlNetIndex]: the platform's
 * driver. The file was written by the lexicon (user_version 1), so a driver that keeps a schema version leaves it as
 * it is ([NetFileSchema]).
 */
@Composable
internal expect fun rememberNetDatabaseOpener(): (String) -> SqlDriver

/** A net file's schema for drivers that ask for one: version 1, nothing to create or migrate. */
internal object NetFileSchema : SqlSchema<QueryResult.Value<Unit>> {
    override val version: Long = 1
    override fun create(driver: SqlDriver): QueryResult.Value<Unit> = QueryResult.Value(Unit)
    override fun migrate(driver: SqlDriver, oldVersion: Long, newVersion: Long, vararg callbacks: AfterVersion): QueryResult.Value<Unit> =
        QueryResult.Value(Unit)
}
