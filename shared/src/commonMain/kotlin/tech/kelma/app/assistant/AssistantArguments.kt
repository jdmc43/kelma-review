package tech.kelma.app.assistant

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** A tool call the model got wrong; the message goes back to the model so it can correct itself. */
internal class AssistantToolException(message: String) : Exception(message)

internal fun toolError(message: String): Nothing = throw AssistantToolException(message)

private val ArgumentJson = Json { ignoreUnknownKeys = true }

internal fun parseToolArguments(raw: String): JsonObject {
    if (raw.isBlank()) return JsonObject(emptyMap())
    val element = try {
        ArgumentJson.parseToJsonElement(raw)
    } catch (failure: SerializationException) {
        toolError("Arguments are not valid JSON: ${failure.message?.take(120)}")
    }
    return element as? JsonObject ?: toolError("Arguments must be a JSON object")
}

internal fun JsonObject.optString(name: String): String? = when (val value = this[name]) {
    null, JsonNull -> null
    is JsonPrimitive -> value.content
    else -> toolError("`$name` must be a string")
}

internal fun JsonObject.requireString(name: String): String =
    optString(name)?.takeIf(String::isNotBlank) ?: toolError("`$name` is required")

internal fun JsonObject.optInt(name: String, range: IntRange): Int? {
    val value = this[name] ?: return null
    if (value == JsonNull) return null
    val number = (value as? JsonPrimitive)?.intOrNull ?: (value as? JsonPrimitive)?.doubleOrNull?.toInt()
        ?: toolError("`$name` must be a whole number")
    if (number !in range) toolError("`$name` must be between ${range.first} and ${range.last}")
    return number
}

internal fun JsonObject.optDouble(name: String, range: ClosedFloatingPointRange<Double>): Double? {
    val value = this[name] ?: return null
    if (value == JsonNull) return null
    val number = (value as? JsonPrimitive)?.doubleOrNull ?: toolError("`$name` must be a number")
    if (number !in range) toolError("`$name` must be between ${range.start} and ${range.endInclusive}")
    return number
}

internal fun JsonObject.optBoolean(name: String): Boolean? {
    val value = this[name] ?: return null
    if (value == JsonNull) return null
    return (value as? JsonPrimitive)?.booleanOrNull ?: toolError("`$name` must be true or false")
}

internal fun JsonObject.stringList(name: String, maxItems: Int): List<String> {
    val value = this[name] ?: return emptyList()
    if (value == JsonNull) return emptyList()
    val array = value as? JsonArray ?: toolError("`$name` must be a list of strings")
    if (array.size > maxItems) toolError("`$name` has more than $maxItems items")
    return array.map { item ->
        (item as? JsonPrimitive)?.content ?: toolError("`$name` must be a list of strings")
    }
}

internal fun JsonObject.fieldMap(name: String): Map<String, String> {
    val value = this[name] ?: return emptyMap()
    if (value == JsonNull) return emptyMap()
    val obj = value as? JsonObject ?: toolError("`$name` must be an object of field name to text")
    return obj.mapValues { (field, text) ->
        (text as? JsonPrimitive)?.takeIf { it.isString }?.content ?: toolError("Field `$field` must be text")
    }
}

internal fun JsonObject.objectList(name: String, maxItems: Int): List<JsonObject> {
    val value = this[name] ?: return emptyList()
    if (value == JsonNull) return emptyList()
    val array = value as? JsonArray ?: toolError("`$name` must be a list")
    if (array.size > maxItems) toolError("`$name` has more than $maxItems items; split the change")
    return array.map { it as? JsonObject ?: toolError("Every item of `$name` must be an object") }
}

internal fun JsonObject.optObject(name: String): JsonObject? = when (val value = this[name]) {
    null, JsonNull -> null
    is JsonObject -> value
    else -> toolError("`$name` must be an object")
}
