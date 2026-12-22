package tech.kelma.app.words

import app.cash.sqldelight.db.SqlDriver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileSystem
import okio.GzipSource
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use

/** The Kelma lexicon's version these rules were tested with (@kelma/words' LEXICON_VERSION). */
internal const val LexiconVersion = "v2026.12.22"

/** The version before, whose nets this device may still keep. */
internal const val OldLexiconVersion = "v2026.12.14-6"

/** Where servers and apps download a net: the lexicon's GitHub release (CC BY-SA 4.0). */
internal fun lexiconReleaseUrl(code: String, version: String = LexiconVersion): String =
    "https://github.com/jdmc43/kelma-lexicon/releases/download/$version/$code.json.gz"

/** A net's SQLite file in the release (gzipped): the app looks words up in it instead of holding the net in memory. */
internal fun lexiconDatabaseUrl(code: String, version: String = LexiconVersion): String =
    "https://github.com/jdmc43/kelma-lexicon/releases/download/$version/$code.sqlite.gz"

/** A language with a lexicon net: its code (KelmaSync's language), its own name, and a dialect's base. */
internal data class LexiconLanguage(val code: String, val name: String, val english: String, val base: String? = null)

internal val LexiconLanguages = listOf(
    LexiconLanguage("de", "Deutsch", "German"),
    LexiconLanguage("es", "Español", "Spanish"),
    LexiconLanguage("fr", "Français", "French"),
    LexiconLanguage("it", "Italiano", "Italian"),
    LexiconLanguage("pt", "Português", "Portuguese"),
    LexiconLanguage("nl", "Nederlands", "Dutch"),
    LexiconLanguage("sv", "Svenska", "Swedish"),
    LexiconLanguage("da", "Dansk", "Danish"),
    LexiconLanguage("nb", "Norsk", "Norwegian"),
    LexiconLanguage("ro", "Română", "Romanian"),
    LexiconLanguage("pl", "Polski", "Polish"),
    LexiconLanguage("cs", "Čeština", "Czech"),
    LexiconLanguage("ru", "Русский", "Russian"),
    LexiconLanguage("uk", "Українська", "Ukrainian"),
    LexiconLanguage("el", "Ελληνικά", "Greek"),
    LexiconLanguage("ar", "Arabic (MSA)", "Arabic"),
    LexiconLanguage("ary", "Darija", "Moroccan Arabic", base = "ar"),
    LexiconLanguage("zh", "中文", "Chinese"),
    LexiconLanguage("yue", "粵語", "Cantonese"),
    LexiconLanguage("ja", "日本語", "Japanese"),
    LexiconLanguage("he", "עברית", "Hebrew"),
    LexiconLanguage("fa", "فارسی", "Persian"),
    LexiconLanguage("ur", "اردو", "Urdu"),
    LexiconLanguage("th", "ไทย", "Thai"),
    LexiconLanguage("en", "English", "English"),
)

internal fun lexiconLanguage(code: String): LexiconLanguage? = LexiconLanguages.firstOrNull { it.code == code }

/** Gzipped bytes as text (a net file). */
internal fun gunzipText(bytes: ByteArray): String = GzipSource(Buffer().write(bytes)).buffer().use { it.readUtf8() }

/**
 * Where a net's database comes from in the app: [pathFor] gives the file the cache keeps (or would keep) a name in,
 * [fetchTo] streams a URL's bytes into a file, [openDatabase] opens a database file, [forget] removes a cache entry.
 */
internal class NetFiles(
    val pathFor: (String) -> String?,
    val fetchTo: suspend (url: String, file: Path) -> Unit,
    val openDatabase: (String) -> SqlDriver,
    val forget: (String) -> Unit = {},
    val files: FileSystem = FileSystem.SYSTEM,
)

/**
 * The lexicon's nets on this device: each downloaded once and cached (so the Words view works offline after); a
 * dialect's with its base language's behind it. With [netFiles] (the app), a net is its SQLite file, downloaded
 * gzipped straight to the cache, unzipped file to file (never whole in memory), opened where it is kept, and a word is
 * looked up in it (50–150 MB a language held as JSON; a phone can't); without them (tests), the JSON net is read into
 * memory.
 */
internal class WordLexicon(
    private val read: (String) -> ByteArray?,
    private val write: (String, ByteArray) -> Unit,
    private val download: suspend (String) -> ByteArray,
    private val version: String = LexiconVersion,
    private val netFiles: NetFiles? = null,
) {
    private val mutex = Mutex()
    private val loaded = mutableMapOf<String, CompletableDeferred<LemmaNet>>()
    private var oldNetsForgotten = false

    private fun fileName(code: String) = if (netFiles != null) "lexicon-$version-$code.sqlite" else "lexicon-$version-$code.json.gz"

    private fun databaseFile(code: String): Path? = netFiles?.pathFor?.invoke(fileName(code))?.toPath()

    /** Whether a language's net is on this device already (no download needed). */
    fun cached(code: String): Boolean = netFiles?.let { files -> databaseFile(code)?.let(files.files::exists) == true } ?: (read(fileName(code)) != null)

    private suspend fun fromDatabase(code: String, files: NetFiles): LemmaNet {
        val target = databaseFile(code) ?: error("The $code lemma list has nowhere to be kept on this device")
        if (!files.files.exists(target)) {
            // Downloaded gzipped beside it, unzipped beside it, then moved into place: a file that is there is whole.
            val gzipped = "$target.download".toPath()
            val unzipped = "$target.part".toPath()
            try {
                files.fetchTo(lexiconDatabaseUrl(code, version), gzipped)
                withContext(Dispatchers.Default) {
                    files.files.source(gzipped).use { raw ->
                        GzipSource(raw).buffer().use { source -> files.files.sink(unzipped).buffer().use { it.writeAll(source) } }
                    }
                    files.files.atomicMove(unzipped, target)
                }
            } finally {
                files.files.delete(gzipped, mustExist = false)
                files.files.delete(unzipped, mustExist = false)
            }
        }
        forgetOldNets(files)
        return withContext(Dispatchers.Default) { LemmaNet(SqlNetIndex(files.openDatabase(target.toString()))) }
    }

    // Nets of the version before (1.0.35 kept each as JSON): no longer read.
    private fun forgetOldNets(files: NetFiles) {
        if (oldNetsForgotten) return
        oldNetsForgotten = true
        LexiconLanguages.forEach { language ->
            listOf("json.gz", "sqlite").forEach { runCatching { files.forget("lexicon-$OldLexiconVersion-${language.code}.$it") } }
        }
    }

    private suspend fun own(code: String): LemmaNet {
        val (deferred, mine) = mutex.withLock {
            loaded[code]?.let { it to false } ?: CompletableDeferred<LemmaNet>().also { loaded[code] = it }.let { it to true }
        }
        if (!mine) return deferred.await()
        try {
            netFiles?.let { return fromDatabase(code, it).also(deferred::complete) }
            val bytes = read(fileName(code)) ?: download(lexiconReleaseUrl(code, version)).also { write(fileName(code), it) }
            return LemmaNet.parse(gunzipText(bytes)).also(deferred::complete)
        } catch (failure: Exception) {
            mutex.withLock { loaded.remove(code) }
            deferred.completeExceptionally(failure)
            throw failure
        }
    }

    /** The net for a language (a dialect's over its base's). Throws when it can't be read or downloaded. */
    suspend fun net(code: String): WordNet {
        val language = requireNotNull(lexiconLanguage(code)) { "No word list for $code" }
        val net = own(code)
        return language.base?.let { BasedNet(net, own(it)) } ?: net
    }
}
