package tech.kelma.app

import tech.kelma.plugin.KelmaNoteTypeEdit
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind

/**
 * A plugin's change made with the note type editor's own operations, so its rules hold: a field's name is checked,
 * a renamed field is renamed in the templates, a deleted one leaves them. [otherNames] are the other note types'.
 */
internal fun NotetypeDraft.edited(edit: KelmaNoteTypeEdit, otherNames: Collection<String>): NotetypeDraft =
    when (edit) {
        is KelmaNoteTypeEdit.Rename -> {
            val name = edit.name.trim()
            require(otherNames.none { it.trim().equals(name, ignoreCase = true) }) {
                "There's already a note type called $name"
            }
            renamed(name)
        }
        is KelmaNoteTypeEdit.SetCss -> withCss(edit.css)
        is KelmaNoteTypeEdit.SetTemplate -> {
            val template = templates.getOrNull(edit.index)
                ?: throw KelmaPluginException(Kind.NotFound, "$name has no card template ${edit.index}")
            val renamed = edit.name.trim()
            require(renamed.isNotEmpty()) { "A card template needs a name" }
            require(templates.withIndex().none { (i, other) -> i != edit.index && other.name.equals(renamed, true) }) {
                "There is already a card template called $renamed"
            }
            withTemplate(edit.index, template.copy(name = renamed, front = edit.front, back = edit.back))
        }
        is KelmaNoteTypeEdit.AddField -> addField(edit.name).let { added ->
            edit.position?.let { added.moveField(added.fields.lastIndex, added.position(it)) } ?: added
        }
        is KelmaNoteTypeEdit.RenameField -> renameField(field(edit.from), edit.to)
        is KelmaNoteTypeEdit.MoveField -> moveField(field(edit.name), position(edit.position))
        is KelmaNoteTypeEdit.DeleteField -> deleteField(field(edit.name))
        is KelmaNoteTypeEdit.AddTemplate -> addTemplate(0, edit.name).let { added ->
            val index = added.templates.lastIndex
            added.withTemplate(index, added.templates[index].copy(front = edit.front, back = edit.back))
        }
        is KelmaNoteTypeEdit.DeleteTemplate -> {
            if (edit.index !in templates.indices) {
                throw KelmaPluginException(Kind.NotFound, "$name has no card template ${edit.index}")
            }
            removeTemplate(edit.index)
        }
    }

private fun NotetypeDraft.field(name: String): Int = fields.indexOfFirst { it.name == name }.takeIf { it >= 0 }
    ?: throw KelmaPluginException(Kind.NotFound, "${this.name} has no field called $name")

private fun NotetypeDraft.position(position: Int): Int {
    require(position in fields.indices) { "A field's position is 0 to ${fields.lastIndex}" }
    return position
}
