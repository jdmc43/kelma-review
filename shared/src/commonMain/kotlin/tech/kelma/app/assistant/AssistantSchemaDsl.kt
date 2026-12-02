package tech.kelma.app.assistant

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Builds one OpenAI-style function tool with a strict JSON-schema object for its arguments. */
internal fun assistantTool(
    name: String,
    description: String,
    required: List<String> = emptyList(),
    properties: JsonObjectBuilder.() -> Unit = {},
): JsonObject = buildJsonObject {
    put("type", "function")
    putJsonObject("function") {
        put("name", name)
        put("description", description)
        put("parameters", objectSchema(required, properties))
    }
}

internal fun objectSchema(required: List<String>, properties: JsonObjectBuilder.() -> Unit): JsonObject =
    buildJsonObject {
        put("type", "object")
        put("additionalProperties", false)
        if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(it) } }
        putJsonObject("properties", properties)
    }

internal fun JsonObjectBuilder.stringProperty(name: String, description: String, enum: List<String> = emptyList()) {
    putJsonObject(name) {
        put("type", "string")
        put("description", description)
        if (enum.isNotEmpty()) putJsonArray("enum") { enum.forEach { add(it) } }
    }
}

internal fun JsonObjectBuilder.integerProperty(name: String, description: String, minimum: Int, maximum: Int) {
    putJsonObject(name) {
        put("type", "integer")
        put("description", description)
        put("minimum", minimum)
        put("maximum", maximum)
    }
}

internal fun JsonObjectBuilder.numberProperty(name: String, description: String, minimum: Double, maximum: Double) {
    putJsonObject(name) {
        put("type", "number")
        put("description", description)
        put("minimum", minimum)
        put("maximum", maximum)
    }
}

internal fun JsonObjectBuilder.booleanProperty(name: String, description: String) {
    putJsonObject(name) {
        put("type", "boolean")
        put("description", description)
    }
}

internal fun JsonObjectBuilder.stringArrayProperty(name: String, description: String, maxItems: Int) {
    putJsonObject(name) {
        put("type", "array")
        put("description", description)
        put("maxItems", maxItems)
        putJsonObject("items") { put("type", "string") }
    }
}

/** A `{ fieldName: html }` map. */
internal fun JsonObjectBuilder.fieldMapProperty(name: String, description: String) {
    putJsonObject(name) {
        put("type", "object")
        put("description", description)
        putJsonObject("additionalProperties") { put("type", "string") }
    }
}

internal fun JsonObjectBuilder.objectProperty(
    name: String,
    description: String,
    required: List<String> = emptyList(),
    properties: JsonObjectBuilder.() -> Unit,
) {
    val schema = objectSchema(required, properties)
    put(name, JsonObject(mapOf("description" to JsonPrimitive(description)) + schema))
}

internal fun JsonObjectBuilder.objectArrayProperty(
    name: String,
    description: String,
    maxItems: Int,
    required: List<String> = emptyList(),
    properties: JsonObjectBuilder.() -> Unit,
) {
    putJsonObject(name) {
        put("type", "array")
        put("description", description)
        put("minItems", 1)
        put("maxItems", maxItems)
        put("items", objectSchema(required, properties))
    }
}
