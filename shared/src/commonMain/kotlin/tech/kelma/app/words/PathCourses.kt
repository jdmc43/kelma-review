package tech.kelma.app.words

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The lexicon's courses on this device: each downloaded once (under half a megabyte) and kept, then read offline. */
internal class PathCourses(
    private val read: (String) -> ByteArray?,
    private val write: (String, ByteArray) -> Unit,
    private val download: suspend (String) -> ByteArray,
    private val version: String = LexiconVersion,
) {
    private val mutex = Mutex()
    private val loaded = HashMap<String, Course>()

    private fun fileName(code: String) = "lexicon-$version-$code.course.json.gz"

    /** Whether a language's course is on this device already. */
    fun cached(code: String): Boolean = code in loaded || read(fileName(code)) != null

    /** Throws when it can't be downloaded or read. */
    suspend fun course(code: String): Course = mutex.withLock {
        loaded[code]?.let { return it }
        withContext(Dispatchers.Default) {
            val bytes = read(fileName(code)) ?: download(lexiconCourseUrl(code, version)).also { write(fileName(code), it) }
            Course.parse(gunzipText(bytes))
        }.also { loaded[code] = it }
    }
}

/** A language's course in the lexicon's release, beside its net. */
internal fun lexiconCourseUrl(code: String, version: String = LexiconVersion): String =
    "https://github.com/jdmc43/kelma-lexicon/releases/download/$version/$code.course.json.gz"

/** Languages with a course: every one with a net but English (the cards' other side). */
internal val PathLanguages: List<LexiconLanguage> get() = LexiconLanguages.filter { it.code != "en" }
