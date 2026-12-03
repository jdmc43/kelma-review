package tech.kelma.app.assistant

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tech.kelma.app.FieldStylePresets
import tech.kelma.app.FormattingMatch
import tech.kelma.app.FormattingRule
import tech.kelma.app.FormattingValueStyle
import tech.kelma.app.SyncNotetype
import tech.kelma.app.formattingPreviews
import tech.kelma.app.formattingRules
import tech.kelma.app.withCompiledFormatting

/**
 * `set_formatting_rules`: the note type's formatting rules ("colour der nouns blue" becomes "when Gender is der,
 * Word is blue"), compiled into its templates and CSS like the Formatting rules screen does, never hand-written
 * CSS. The preview renders notes with the different values before and after.
 */
internal fun AssistantResolver.proposeFormattingRules(arguments: JsonObject): AssistantProposalDraft {
    val notetype = notetype(arguments.requireString("note_type"))
    val names = fieldNames(notetype)
    val rules = arguments.objectList("rules", 10).mapIndexed { index, rule -> parseRule(rule, names, "Rule ${index + 1}") }
    val after = notetype.withCompiledFormatting(rules)
    if (after.definition == notetype.definition) toolError("Nothing would change: the note type already has these rules")
    val noteCount = snapshot.collection.notes.values.count { it.notetypeId == notetype.notetypeId }
    val cards = previewCards(notetype, after, rules, arguments.optString("preview_note_id"))
    val before = notetype.definition.formattingRules()
    return AssistantProposalDraft(
        AssistantChange.UpdateNotetype(notetype, after),
        AssistantPreview(
            "Formatting rules for ${notetype.name}",
            listOf(
                "Affects ${noteCount.plural("note")} of this type",
                "Kelma writes the template markup and CSS (no scripts), so it also shows in Anki",
            ),
            listOf(
                AssistantDiff(
                    "Formatting rules",
                    listOf(AssistantDiffRow("Rules", before.describe().takeIf { before.isNotEmpty() }, rules.describe().ifEmpty { "(none)" })),
                ),
            ),
            cards = cards,
        ),
        buildJsonObject {
            put("notes_affected", noteCount)
            put("rules", rules.size)
        },
    )
}

private fun AssistantResolver.parseRule(rule: JsonObject, names: List<String>, where: String): FormattingRule {
    fun field(name: String): String = names.firstOrNull { it == name } ?: names.firstOrNull { it.equals(name, ignoreCase = true) }
        ?: toolError("$where: no field \"$name\". Fields: ${names.joinToString()}")
    val match = when (rule.optString("match") ?: "is") {
        "is" -> FormattingMatch.Is
        "starts" -> FormattingMatch.StartsWith
        else -> toolError("$where: `match` must be is or starts")
    }
    val styles = rule.objectList("styles", 30).mapIndexed { index, style ->
        val values = style.stringList("values", 20).map(String::trim).filter(String::isNotEmpty)
        if (values.isEmpty()) toolError("$where, style ${index + 1}: give at least one value")
        val color = style.optString("color")?.trim()?.takeIf(String::isNotEmpty)
        val highlight = style.optString("highlight")?.trim()?.takeIf(String::isNotEmpty)
        listOfNotNull(color, highlight).firstOrNull { !FieldStylePresets.isColor(it) }?.let {
            toolError("$where: \"$it\" is not a colour. Use ${FieldStylePresets.colors.joinToString { preset -> preset.id }} or #rrggbb")
        }
        FormattingValueStyle(
            values = values,
            color = color?.let { FieldStylePresets.preset(it)?.id ?: it.lowercase() },
            highlight = highlight?.let { FieldStylePresets.preset(it)?.id ?: it.lowercase() },
            bold = style.optBoolean("bold") == true,
            italic = style.optBoolean("italic") == true,
            underline = style.optBoolean("underline") == true,
        ).also { if (!it.hasStyle) toolError("$where, style ${index + 1}: give a colour, highlight, bold, italic or underline") }
    }
    if (styles.isEmpty()) toolError("$where: give at least one style")
    val targets = rule.stringList("targets", 20).map(::field)
    if (targets.isEmpty()) toolError("$where: give the fields to style in `targets`")
    return FormattingRule(field(rule.requireString("field")), targets.distinct(), match, styles)
}

private fun AssistantResolver.previewCards(
    notetype: SyncNotetype,
    after: SyncNotetype,
    rules: List<FormattingRule>,
    previewNoteId: String?,
): List<AssistantCardPreview> {
    val chosen = previewNoteId?.let(::note)?.also {
        if (it.notetypeId != notetype.notetypeId) toolError("preview_note_id is not a ${notetype.name} note")
    }
    val previews = formattingPreviews(snapshot.collection, notetype, after, rules)
    if (chosen == null) return previews.take(MaxPreviewCards)
    val card = cardsOf(chosen.guid).firstOrNull()
    val first = AssistantCardPreview(
        chosen.fields.firstOrNull().orEmpty().truncated(40),
        renderPreviewCard(chosen, notetype, card?.ord ?: 0, card?.deckName.orEmpty()),
        renderPreviewCard(chosen, after, card?.ord ?: 0, card?.deckName.orEmpty()),
    )
    return (listOf(first) + previews).take(MaxPreviewCards)
}

/** Rules in words, as the learner reads them in the preview. */
internal fun List<FormattingRule>.describe(): String = joinToString("\n") { rule ->
    "When ${rule.field} ${rule.match.label} … → ${rule.targets.joinToString()}:\n" + rule.styles.joinToString("\n") { style ->
        val looks = listOfNotNull(
            style.color?.let { FieldStylePresets.preset(it)?.label?.lowercase() ?: it },
            style.highlight?.let { "highlighted ${FieldStylePresets.preset(it)?.label?.lowercase() ?: it}" },
            "bold".takeIf { style.bold },
            "italic".takeIf { style.italic },
            "underlined".takeIf { style.underline },
        )
        "  ${style.values.joinToString(" or ")}: ${looks.joinToString(", ")}"
    }
}
