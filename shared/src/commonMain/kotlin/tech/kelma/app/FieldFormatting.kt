package tech.kelma.app

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A note type's formatting rules: "when field **Gender** is **der**, **Word** is blue". They live in the note
 * type's definition under [FormattingKey] (synced with it, ignored by Anki) and are compiled into ordinary
 * template markup and CSS by [NotetypeFormatting], so they render everywhere without scripts.
 */
@Serializable
data class FormattingRule(
    /** The field whose value decides the style. */
    val field: String,
    /** The fields that get the style (the deciding field may be one of them). */
    val targets: List<String>,
    val match: FormattingMatch = FormattingMatch.Is,
    val styles: List<FormattingValueStyle> = emptyList(),
)

@Serializable
enum class FormattingMatch(val label: String) {
    /** The field is one of the values (one word of it, so "m f" matches both m and f). */
    @SerialName("is")
    Is("is"),

    /** The field starts with one of the values, e.g. the article of "der Hund". */
    @SerialName("starts")
    StartsWith("starts with"),
}

/** The style for fields whose value is one of [values] (compared ignoring case). */
@Serializable
data class FormattingValueStyle(
    val values: List<String>,
    /** A [FieldStylePresets] id or `#rrggbb`. */
    val color: String? = null,
    /** A highlight (background) [FieldStylePresets] id or `#rrggbb`. */
    val highlight: String? = null,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
) {
    val hasStyle: Boolean get() = color != null || highlight != null || bold || italic || underline
}

@Serializable
private data class FormattingDocument(val version: Int = FormattingVersion, val rules: List<FormattingRule> = emptyList())

internal const val FormattingKey = "kelmaFormatting"
private const val FormattingVersion = 1
private val FormattingJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    explicitNulls = false
}

/** The rules stored in this note-type definition; unreadable or newer-version rules read as none. */
fun JsonObject.formattingRules(): List<FormattingRule> {
    val stored = this[FormattingKey] as? JsonObject ?: return emptyList()
    return try {
        FormattingJson.decodeFromJsonElement(FormattingDocument.serializer(), stored)
            .takeIf { it.version <= FormattingVersion }
            ?.rules
            .orEmpty()
    } catch (unreadable: SerializationException) {
        emptyList()
    } catch (unreadable: IllegalArgumentException) {
        emptyList()
    }
}

/**
 * This definition with [rules] stored (cleaned up). Templates and CSS are not compiled. Removing every rule
 * keeps an empty list, which tells [NotetypeFormatting.compile] to take the generated markup out; a note type
 * without the key at all (never had rules, or lost them on a trip through another app) is left alone.
 */
fun JsonObject.withFormattingRules(rules: List<FormattingRule>): JsonObject {
    if (rules.isEmpty() && FormattingKey !in this) return this
    val cleaned = rules.mapNotNull(FormattingRule::cleaned)
    val document = FormattingJson.encodeToJsonElement(FormattingDocument.serializer(), FormattingDocument(rules = cleaned))
    return JsonObject(this + (FormattingKey to document))
}

/** Trimmed values without blanks or case-insensitive repeats; rows without a value or a style are dropped. */
internal fun FormattingRule.cleaned(): FormattingRule? {
    val targets = targets.map(String::trim).filter(String::isNotEmpty).distinct()
    val styles = styles.mapNotNull { style ->
        val values = style.values.map(String::trim).filter(String::isNotEmpty).distinctBy(String::lowercase)
        style.copy(values = values).takeIf { values.isNotEmpty() && it.hasStyle }
    }
    if (field.isBlank() || targets.isEmpty() || styles.isEmpty()) return null
    return copy(field = field.trim(), targets = targets, styles = styles)
}

/**
 * The note type after renaming field [from] to [to] everywhere its formatting rules mention it. Template
 * references are the caller's job (Anki templates name fields), so compile afterwards.
 */
fun JsonObject.renameFormattingField(from: String, to: String): JsonObject =
    withFormattingRules(
        formattingRules().map { rule ->
            rule.copy(
                field = if (rule.field == from) to else rule.field,
                targets = rule.targets.map { if (it == from) to else it },
            )
        },
    )

/** The note type after field [name] is deleted: rules deciding on it go, and it stops being a target. */
fun JsonObject.removeFormattingField(name: String): JsonObject =
    withFormattingRules(
        formattingRules().filter { it.field != name }.map { rule -> rule.copy(targets = rule.targets - name) },
    )

/** Field names of a definition in order (`flds[].name`), as templates reference them. */
internal fun JsonObject.formattingFieldNames(): List<String> =
    (this["flds"] as? JsonArray).orEmpty().mapNotNull { element ->
        ((element as? JsonObject)?.get("name") as? JsonPrimitive)?.content
    }

/** Rules whose fields no longer exist (renamed or deleted in another app); they compile to nothing. */
fun JsonObject.brokenFormattingRules(): List<FormattingRule> {
    val names = formattingFieldNames().toSet()
    return formattingRules().filter { rule -> rule.field !in names || rule.targets.none(names::contains) }
}
