package tech.kelma.app.words

import kotlinx.coroutines.test.runTest
import tech.kelma.app.JvmMediaCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The app's lexicon: each net's SQLite file downloaded once, kept in the cache, and looked up in place. */
class WordLexiconDatabaseTest {
    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    @Test
    fun aNetsDatabaseIsDownloadedOnceAndLookedUpWhereItIsKept() = runTest {
        val database = File(checkNotNull(javaClass.getResource("/words/nets-db/de.sqlite")).toURI()).readBytes()
        val cache = JvmMediaCache(Files.createTempDirectory("kelma-lexicon").toFile())
        val downloads = mutableListOf<String>()
        fun lexicon() = WordLexicon(cache::read, cache::write, { url -> downloads += url; gzip(database) }, pathOf = cache::pathOf, openDatabase = ::openNetDatabase)

        val first = lexicon()
        assertFalse(first.cached("de"))
        val net = first.net("de")
        assertEquals("de:Haus", net.lookup("Häusern").first().id)
        assertEquals(listOf("https://github.com/jdmc43/kelma-lexicon/releases/download/$LexiconVersion/de.sqlite.gz"), downloads)
        assertTrue(first.cached("de"))

        // Another start of the app: from the cache, offline.
        assertEquals("de:gehen", lexicon().net("de").lookup("ging").first().id)
        assertEquals(1, downloads.size)
    }
}
