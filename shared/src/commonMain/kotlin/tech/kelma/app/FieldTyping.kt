package tech.kelma.app

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The built-in typing schemes, in menu order. CJK has none: the system input method does that best. */
object TypingSchemes {
    val builtIns: List<TypingScheme> = listOf(
        RussianScheme,
        GreekScheme,
        BetaCodeScheme,
        HebrewScheme,
        ArabicScheme,
        GeorgianScheme,
        GeorgianKeyboardScheme,
    )

    const val CustomId = "custom"

    fun builtIn(id: String?): TypingScheme? = builtIns.firstOrNull { it.id == id }
}

/**
 * A field's typing conversion, stored in the note type with the field (`flds[i].kelmaInput`, ignored by Anki):
 * a built-in scheme, optionally extended by the learner's own [map] entries, or [TypingSchemes.CustomId] with
 * only the learner's map (case as typed).
 */
data class FieldTypingSetting(val scheme: String, val map: Map<String, String> = emptyMap()) {
    /** The scheme this setting types with, or null if it names an unknown scheme or an empty custom map. */
    fun typingScheme(): TypingScheme? {
        val entries = map.filter { (key, value) -> key.isNotEmpty() && key.length <= MaxKeyLength && value.length <= MaxValueLength }
            .entries.take(MaxEntries).associate { it.key to it.value }
        val base = TypingSchemes.builtIn(scheme)
        return when {
            base != null && entries.isEmpty() -> base
            base != null -> base.copy(sequences = base.sequences + entries)
            scheme == TypingSchemes.CustomId && entries.isNotEmpty() ->
                TypingScheme(TypingSchemes.CustomId, "Custom", "", TypingCase.Exact, entries)
            else -> null
        }
    }

    companion object {
        const val MaxEntries = 300
        const val MaxKeyLength = 8
        const val MaxValueLength = 16
    }
}

internal const val FieldTypingKey = "kelmaInput"

/** Each field's typing setting in order (null where the field has none). */
fun JsonObject.fieldTypingSettings(): List<FieldTypingSetting?> =
    (this["flds"] as? JsonArray).orEmpty().map { element -> (element as? JsonObject)?.typing() }

/** This definition with field [index]'s typing setting replaced (null turns it off). */
fun JsonObject.withFieldTyping(index: Int, setting: FieldTypingSetting?): JsonObject {
    val fields = (this["flds"] as? JsonArray) ?: return this
    val field = fields.getOrNull(index) as? JsonObject ?: return this
    return JsonObject(this + ("flds" to JsonArray(fields.toMutableList().also { it[index] = field.withTyping(setting) })))
}

/** The typing setting of one field object (`flds[i]`). */
fun JsonObject.typing(): FieldTypingSetting? = (this[FieldTypingKey] as? JsonObject)?.typingSetting()

/** One field object (`flds[i]`) with its typing setting replaced (null turns it off). */
fun JsonObject.withTyping(setting: FieldTypingSetting?): JsonObject =
    if (setting == null) JsonObject(this - FieldTypingKey) else JsonObject(this + (FieldTypingKey to setting.json()))

private fun JsonObject.typingSetting(): FieldTypingSetting? {
    val scheme = (this["scheme"] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) ?: return null
    val map = (this["map"] as? JsonObject).orEmpty().mapNotNull { (key, value) -> (value as? JsonPrimitive)?.content?.let { key to it } }.toMap()
    return FieldTypingSetting(scheme, map)
}

private fun FieldTypingSetting.json(): JsonObject = buildJsonObject {
    put("scheme", scheme)
    if (map.isNotEmpty()) put("map", JsonObject(map.mapValues { JsonPrimitive(it.value) }))
}

/** A text field's content and selection, independent of the UI toolkit. */
data class TypedText(val text: String, val selectionStart: Int, val selectionEnd: Int)

/**
 * The field after an edit from [previous] to [current]. One typed character goes through the scheme (the
 * text before the cursor may change, e.g. ц + h becomes ч); pastes, deletions and anything else stay as they
 * are, so the raw text always remains editable.
 */
fun TypingScheme.afterEdit(previous: TypedText, current: TypedText): TypedText {
    val cursor = current.selectionStart
    if (cursor != current.selectionEnd || cursor < 1) return current
    val replacedStart = minOf(previous.selectionStart, previous.selectionEnd).coerceIn(0, previous.text.length)
    val replacedEnd = maxOf(previous.selectionStart, previous.selectionEnd).coerceIn(0, previous.text.length)
    if (cursor != replacedStart + 1) return current
    val typed = current.text[cursor - 1]
    if (current.text != previous.text.replaceRange(replacedStart, replacedEnd, typed.toString())) return current
    val before = current.text.substring(0, cursor - 1)
    val step = type(before, typed)
    if (step.delete == 0 && step.insert == typed.toString() && finals.isEmpty()) return current
    val caret = cursor - 1 - step.delete + step.insert.length
    val text = withFinals(before.dropLast(step.delete) + step.insert + current.text.substring(cursor), caret)
    return TypedText(text, caret, caret)
}
