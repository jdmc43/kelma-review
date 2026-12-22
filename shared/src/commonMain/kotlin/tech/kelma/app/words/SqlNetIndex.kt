package tech.kelma.app.words

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The SQLite format of a net (@kelma/words' netdb.mjs, the lexicon's `<code>.sqlite.gz`). */
internal const val NetDbFormat = "kelma-lemma-db/1"

/**
 * A net's SQLite file: a word is looked up in it (a key's hits, its lemmas, their forms) instead of the language's
 * every form being held in memory (50–150 MB a language as JSON). The same answers as [MemoryNetIndex]: the tables
 * hold what net.mjs builds, in its order.
 */
internal class SqlNetIndex(private val driver: SqlDriver) : NetIndex {
    private val meta: Map<String, String> = query("SELECT key, value FROM meta") { (it.getString(0) ?: "") to (it.getString(1) ?: "") }.toMap()
    override val language: String
    override val rules: LexiconRules
    override val tags: List<String>
    override val baseConfidence: Double?
    override val lemmaCount: Int

    // The lemmas met so far (a lookup's hits share them).
    private val lemmas = HashMap<Long, NetLemma>()

    init {
        require(meta["format"] == NetDbFormat) { "Not a lemma net database (${meta["format"] ?: "no format"})" }
        val json = Json { ignoreUnknownKeys = true }
        language = meta["language"].orEmpty()
        val ruleJson = json.parseToJsonElement(meta["rules"] ?: "{}").jsonObject
        fun rule(name: String) = ruleJson[name]?.jsonPrimitive?.booleanOrNull == true
        rules = LexiconRules(rule("arabic"), rule("stress"), rule("romanian"), rule("fold"), rule("marks"), rule("persian"), rule("unspaced"), rule("darija"))
        tags = (json.parseToJsonElement(meta["tags"] ?: "[]") as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
        baseConfidence = (json.parseToJsonElement(meta["base"] ?: "null") as? JsonObject)?.get("confidence")?.jsonPrimitive?.doubleOrNull
        lemmaCount = meta["lemma_count"]?.toIntOrNull() ?: 0
    }

    private fun <T> query(sql: String, vararg args: Any, row: (SqlCursor) -> T): List<T> =
        driver.executeQuery(null, sql, { cursor ->
            QueryResult.Value(buildList { while (cursor.next().value) add(row(cursor)) })
        }, args.size) {
            args.forEachIndexed { at, arg ->
                when (arg) {
                    is String -> bindString(at, arg)
                    is Long -> bindLong(at, arg)
                    is Int -> bindLong(at, arg.toLong())
                    else -> error("unsupported argument ${arg::class}")
                }
            }
        }.value

    // Columns idx, word, key, pos, count, sources, spelling, id from [first].
    private fun lemmaAt(cursor: SqlCursor, first: Int): NetLemma {
        val index = cursor.getLong(first) ?: 0
        return lemmas.getOrPut(index) {
            if (lemmas.size >= 50_000) lemmas.clear()
            NetLemma(
                index = index.toInt(),
                word = cursor.getString(first + 1).orEmpty(),
                key = cursor.getString(first + 2).orEmpty(),
                pos = cursor.getString(first + 3).orEmpty(),
                count = (cursor.getLong(first + 4) ?: 0).toInt(),
                forms = emptyList(),
                sources = cursor.getString(first + 5),
                spelling = cursor.getString(first + 6).orEmpty(),
            ).also { it.id = cursor.getString(first + 7).orEmpty() }
        }
    }

    private fun hits(table: String, key: String): List<NetHit>? = query(
        "SELECT h.tags, h.reliability, h.spellings, l.idx, l.word, l.key, l.pos, l.count, l.sources, l.spelling, l.id " +
            "FROM $table h JOIN lemmas l ON l.idx = h.lemma WHERE h.key = ? ORDER BY h.ord",
        key,
    ) { cursor ->
        val spellings = cursor.getString(2)?.let { text -> Json.parseToJsonElement(text).jsonArray.map { it.jsonPrimitive.content } }
        NetHit(lemmaAt(cursor, 3), tagIds(cursor.getString(0)), cursor.getDouble(1) ?: 0.0, spellings.orEmpty().toMutableList())
    }.ifEmpty { null }

    private val lemmaColumns = "idx, word, key, pos, count, sources, spelling, id"

    override fun exact(key: String): List<NetHit>? = hits("hits", key)
    override fun folded(key: String): List<NetHit>? = if (rules.folds) hits("folded", key) else null
    override fun lemmasWithKey(key: String): List<NetLemma> = query("SELECT $lemmaColumns FROM lemmas WHERE key = ? ORDER BY idx", key) { lemmaAt(it, 0) }
    override fun lemmaById(id: String): NetLemma? = query("SELECT $lemmaColumns FROM lemmas WHERE id = ?", id) { lemmaAt(it, 0) }.firstOrNull()
    override fun formsOf(lemma: NetLemma): List<NetForm> =
        query("SELECT form, tags FROM forms WHERE lemma = ? ORDER BY ord", lemma.index.toLong()) { NetForm(it.getString(0).orEmpty(), tagIds(it.getString(1)).orEmpty(), null) }

    override fun rankOf(lemma: NetLemma): Int =
        query("SELECT count(*) FROM lemmas WHERE count > ? OR (count = ? AND idx < ?)", lemma.count.toLong(), lemma.count.toLong(), lemma.index.toLong()) {
            (it.getLong(0) ?: 0).toInt() + 1
        }.first()

    override fun byFrequency(): List<LemmaEntry> {
        var rank = 0
        return query("SELECT id, word, pos, spelling, count FROM lemmas ORDER BY count DESC, idx") {
            rank++
            LemmaEntry(it.getString(0).orEmpty(), it.getString(1).orEmpty(), it.getString(2).orEmpty(), it.getString(3).orEmpty(), (it.getLong(4) ?: 0).toInt(), rank, emptyList())
        }
    }

    override fun reading(key: String): String? = query("SELECT value FROM roman WHERE key = ?", key) { it.getString(0) }.firstOrNull()
    /** The words table, its sizes from meta; a line's pieces counted in one question (in chunks). */
    override val dictionary: SegmentDictionary? by lazy {
        val sizes = meta["words_all"]?.let { Json.parseToJsonElement(it).jsonObject } ?: return@lazy null
        object : SegmentDictionary {
            override val total = sizes["total"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            override val size = sizes["size"]?.jsonPrimitive?.doubleOrNull?.toInt() ?: 0
            override val longest = sizes["longest"]?.jsonPrimitive?.doubleOrNull?.toInt() ?: 1
            override fun counts(keys: Set<String>): Map<String, Int> = keys.filter(String::isNotEmpty).chunked(400).flatMap { chunk ->
                query("SELECT key, count FROM words WHERE key IN (${chunk.joinToString(",") { "?" }})", *chunk.toTypedArray()) {
                    it.getString(0).orEmpty() to (it.getLong(1) ?: 0).toInt()
                }
            }.toMap()
        }
    }
    override fun isName(key: String): Boolean = query("SELECT 1 FROM names WHERE key = ?", key) { true }.isNotEmpty()

    private companion object {
        // A hit's tags: NULL (the lemma itself), '' (none) or ids joined by commas.
        fun tagIds(text: String?): List<Int>? = when {
            text == null -> null
            text.isEmpty() -> emptyList()
            else -> text.split(',').map { it.toInt() }
        }
    }
}
