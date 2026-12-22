package tech.kelma.app.words

import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path
import tech.kelma.app.JvmMediaCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The app's lexicon: each net's SQLite file downloaded once, gzipped, straight to the cache, unzipped file to file,
 * and looked up where it is kept; the version before's nets are removed.
 */
class WordLexiconDatabaseTest {
    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    @Test
    fun aNetsDatabaseIsStreamedToTheCacheOnceAndLookedUpWhereItIsKept() = runTest {
        val database = File(checkNotNull(javaClass.getResource("/words/nets-db/de.sqlite")).toURI()).readBytes()
        val directory = Files.createTempDirectory("kelma-lexicon").toFile()
        val cache = JvmMediaCache(directory)
        // The version before's net, still in the cache.
        cache.write("lexicon-$OldLexiconVersion-de.sqlite", byteArrayOf(1, 2, 3))
        val fetched = mutableListOf<String>()
        fun lexicon() = WordLexicon(
            cache::read, cache::write, { error("the JSON nets aren't downloaded any more") },
            netFiles = NetFiles(
                pathFor = cache::pathFor,
                fetchTo = { url: String, file: Path ->
                    fetched += url
                    FileSystem.SYSTEM.write(file) { write(gzip(database)) }
                },
                openDatabase = ::openNetDatabase,
                forget = cache::delete,
            ),
        )

        val first = lexicon()
        assertFalse(first.cached("de"))
        assertEquals("de:Haus", first.net("de").lookup("Häusern").first().id)
        assertEquals(listOf("https://github.com/jdmc43/kelma-lexicon/releases/download/$LexiconVersion/de.sqlite.gz"), fetched)
        assertTrue(first.cached("de"))
        assertEquals(database.size.toLong(), File(cache.pathFor("lexicon-$LexiconVersion-de.sqlite")).length(), "unzipped into place")
        assertTrue(directory.listFiles().orEmpty().none { it.name.endsWith(".download") || it.name.endsWith(".part") }, "nothing half-written left")
        assertNull(cache.read("lexicon-$OldLexiconVersion-de.sqlite"), "the version before's net removed")

        // Another start of the app: from the cache, offline.
        assertEquals("de:gehen", lexicon().net("de").lookup("ging").first().id)
        assertEquals(1, fetched.size)
    }

    @Test
    fun aDownloadThatFailsLeavesNothingBehindAndIsTriedAgain() = runTest {
        val directory = Files.createTempDirectory("kelma-lexicon").toFile()
        val cache = JvmMediaCache(directory)
        var attempts = 0
        val lexicon = WordLexicon(
            cache::read, cache::write, { error("no JSON") },
            netFiles = NetFiles(
                pathFor = cache::pathFor,
                fetchTo = { _: String, file: Path ->
                    attempts++
                    FileSystem.SYSTEM.write(file) { write(byteArrayOf(31, -117, 8)) }
                    error("the connection dropped")
                },
                openDatabase = ::openNetDatabase,
            ),
        )
        assertTrue(runCatching { lexicon.net("de") }.isFailure)
        assertFalse(lexicon.cached("de"))
        assertTrue(directory.listFiles().orEmpty().isEmpty(), "no partial file: ${directory.listFiles()?.map { it.name }}")
        assertTrue(runCatching { lexicon.net("de") }.isFailure)
        assertEquals(2, attempts, "tried again")
    }
}
