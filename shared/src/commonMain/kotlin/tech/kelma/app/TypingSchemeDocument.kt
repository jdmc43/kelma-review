package tech.kelma.app

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The built-in typing schemes as data (`docs/typing/typing-schemes.v1.json`, generated from Kotlin with
 * `KELMA_WRITE_TYPING_SCHEMES=1`). The web review ships a byte-identical copy and runs the same algorithm on it,
 * so a field converts the same way in every editor; each scheme's samples are checked on both sides.
 */
internal object TypingSchemeDocument {
    const val Version = 1

    fun document(): JsonObject = JsonObject(
        linkedMapOf(
            "version" to JsonPrimitive(Version),
            "schemes" to JsonArray(TypingSchemes.builtIns.map(::scheme)),
        ),
    )

    private fun scheme(scheme: TypingScheme): JsonObject = JsonObject(
        linkedMapOf(
            "id" to JsonPrimitive(scheme.id),
            "name" to JsonPrimitive(scheme.name),
            "shortName" to JsonPrimitive(scheme.shortName),
            "language" to JsonPrimitive(scheme.language),
            "case" to JsonPrimitive(scheme.case.key),
            "sequences" to strings(scheme.sequences),
            "marks" to strings(scheme.marks),
            "markBases" to JsonPrimitive(scheme.markBases),
            "markGroups" to JsonArray(scheme.markGroups.map(::JsonPrimitive)),
            "markOrder" to JsonPrimitive(scheme.markOrder),
            "finals" to strings(scheme.finals.entries.associate { (medial, final) -> medial.toString() to final.toString() }),
            "help" to JsonPrimitive(scheme.help),
            "samples" to JsonArray(scheme.samples.map { (typed, shown) -> JsonArray(listOf(JsonPrimitive(typed), JsonPrimitive(shown))) }),
        ),
    )

    private fun strings(map: Map<String, String>): JsonObject = JsonObject(map.mapValues { JsonPrimitive(it.value) })
}
