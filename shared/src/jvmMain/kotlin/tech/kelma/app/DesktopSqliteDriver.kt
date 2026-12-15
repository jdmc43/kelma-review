package tech.kelma.app

import app.cash.sqldelight.Query
import app.cash.sqldelight.driver.jdbc.JdbcDriver
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The desktop collection database: one SQLite connection per thread, as SQLDelight's JdbcSqliteDriver, but every
 * transaction takes the write lock when it begins (`BEGIN IMMEDIATE`) and a connection that meets another's lock
 * waits for it. JdbcSqliteDriver begins deferred transactions, so a transaction that read and then wrote (saving
 * an answer) failed at once with SQLITE_BUSY when another thread was writing (the Browse index, a tip or a
 * guided-review step). Android and iOS write on one connection already.
 *
 * The database is in WAL mode: a long write (saving a sync's acknowledgements, an import) no longer keeps the other
 * threads from reading (in the default rollback-journal mode a writer that spills its cache locks out readers, which
 * then failed with "database is locked" after the busy timeout and closed the app). Writers still take turns; one
 * waits up to a minute for another.
 */
internal class DesktopSqliteDriver(private val url: String) : JdbcDriver() {
    private val properties = Properties().apply {
        setProperty("busy_timeout", BusyTimeoutMillis.toString())
        setProperty("transaction_mode", "IMMEDIATE")
        setProperty("journal_mode", "WAL")
        // (WAL's usual pairing: durable at each checkpoint, and no fsync on every commit.)
        setProperty("synchronous", "NORMAL")
    }
    private val connections = ThreadLocal<Connection>()
    private val opened = ConcurrentLinkedQueue<Connection>()
    private val listeners = linkedMapOf<String, MutableSet<Query.Listener>>()

    override fun getConnection(): Connection = connections.get()
        ?: DriverManager.getConnection(url, properties).also {
            connections.set(it)
            opened += it
        }

    /** Each thread keeps its connection until the driver closes. */
    override fun closeConnection(connection: Connection) = Unit

    override fun addListener(vararg queryKeys: String, listener: Query.Listener) {
        synchronized(listeners) { queryKeys.forEach { listeners.getOrPut(it, ::linkedSetOf).add(listener) } }
    }

    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) {
        synchronized(listeners) { queryKeys.forEach { listeners[it]?.remove(listener) } }
    }

    override fun notifyListeners(vararg queryKeys: String) {
        val notified = synchronized(listeners) { queryKeys.flatMapTo(linkedSetOf()) { listeners[it].orEmpty() } }
        notified.forEach(Query.Listener::queryResultsChanged)
    }

    override fun close() {
        generateSequence { opened.poll() }.forEach(Connection::close)
    }

    private companion object {
        const val BusyTimeoutMillis = 60_000
    }
}
