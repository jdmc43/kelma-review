package tech.kelma.app

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** A note type the editor can create, with its ordered fields and generated card templates. */
data class AddNotetype(
    val id: Long,
    val name: String,
    val fieldNames: List<String>,
    val cardOrds: List<Int>,
    val cloze: Boolean = false,
) {
    companion object {
        fun of(notetype: SyncNotetype): AddNotetype = AddNotetype(
            id = notetype.notetypeId,
            name = notetype.name,
            fieldNames = notetype.definition.fieldNames(2),
            cardOrds = notetype.definition.templateOrdinals().ifEmpty { listOf(0) },
            cloze = notetype.definition.isClozeDefinition(),
        )
    }
}

/**
 * Built-in note types available to the editor. Their definitions are merged into the collection so
 * cards created offline render with correct question and answer templates.
 */
object NotetypeCatalog {
    const val BasicId = -1L
    const val BasicReversedId = -2L

    val basic = AddNotetype(BasicId, "Basic", listOf("Front", "Back"), listOf(0))
    val basicReversed = AddNotetype(
        BasicReversedId,
        "Basic (and reversed card)",
        listOf("Front", "Back"),
        listOf(0, 1),
    )
    val builtIns: List<AddNotetype> = listOf(basic, basicReversed)

    val definitions: Map<Long, SyncNotetype> = mapOf(
        BasicId to SyncNotetype(
            notetypeId = BasicId,
            name = basic.name,
            definition = definition(
                basic.fieldNames,
                listOf(template("Card 1", 0, "{{Front}}", "{{FrontSide}}<hr id=answer>{{Back}}")),
            ),
        ),
        BasicReversedId to SyncNotetype(
            notetypeId = BasicReversedId,
            name = basicReversed.name,
            definition = definition(
                basicReversed.fieldNames,
                listOf(
                    template("Card 1", 0, "{{Front}}", "{{FrontSide}}<hr id=answer>{{Back}}"),
                    template("Card 2", 1, "{{Back}}", "{{FrontSide}}<hr id=answer>{{Front}}"),
                ),
            ),
        ),
    )

    fun forId(id: Long): AddNotetype = builtIns.firstOrNull { it.id == id } ?: basic

    private fun definition(fields: List<String>, templates: List<JsonObject>): JsonObject = buildJsonObject {
        putJsonArray("flds") {
            fields.forEach { name -> addJsonObject { put("name", name) } }
        }
        putJsonArray("tmpls") {
            templates.forEach { add(it) }
        }
    }

    private fun template(name: String, ord: Int, qfmt: String, afmt: String): JsonObject = buildJsonObject {
        put("name", name)
        put("ord", ord)
        put("qfmt", qfmt)
        put("afmt", afmt)
    }
}

/**
 * The note types to offer (Add, Note types): the collection's, plus a built-in only while it is in use or no
 * note type of the collection has its name, so a synced "Basic" isn't listed twice. Sorted by name.
 */
internal fun SyncedCollection.listedNotetypes(): List<SyncNotetype> {
    val used = notes.values.mapTo(mutableSetOf(), SyncNote::notetypeId)
    val ownNames = notetypes.values.filter { it.notetypeId !in NotetypeCatalog.definitions }.map { it.name.lowercase() }.toSet()
    return notetypes.values
        .filter { it.notetypeId !in NotetypeCatalog.definitions || it.notetypeId in used || it.name.lowercase() !in ownNames }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, SyncNotetype::name).thenBy(SyncNotetype::notetypeId))
}
