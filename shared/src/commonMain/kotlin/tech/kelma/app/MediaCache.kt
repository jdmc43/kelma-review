package tech.kelma.app

import androidx.compose.runtime.Composable

interface MediaCache {
    val retainsWrites: Boolean get() = true
    fun read(filename: String): ByteArray?
    fun write(filename: String, bytes: ByteArray)
    fun delete(filename: String)
    fun clear()

    /**
     * The file a name is kept in on this device, there yet or not (null: not kept as files), for files written and
     * opened in place (a lexicon net's database). Its directory exists.
     */
    fun pathFor(filename: String): String? = null
}

internal object NoOpMediaCache : MediaCache {
    override val retainsWrites: Boolean = false
    override fun read(filename: String): ByteArray? = null
    override fun write(filename: String, bytes: ByteArray) = Unit
    override fun delete(filename: String) = Unit
    override fun clear() = Unit
}

@Composable
expect fun rememberMediaCache(namespace: String): MediaCache

internal fun mediaCacheKey(filename: String): String =
    platformSha256Hex(filename.encodeToByteArray())

internal fun syncMediaStagingDataKey(filename: String): String = "sync-stage:data:$filename"

internal fun syncMediaStagingVersionKey(filename: String): String = "sync-stage:version:$filename"
