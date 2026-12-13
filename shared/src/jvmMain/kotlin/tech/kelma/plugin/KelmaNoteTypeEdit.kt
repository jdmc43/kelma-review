package tech.kelma.plugin

/**
 * One change to a note type, as its editor makes it. Fields are named as they are when the change applies. Adding,
 * moving or deleting a field moves every note's contents with it; renaming one renames it in the templates too.
 * Adding a card template makes its cards; deleting one deletes them (cloze note types keep their one template).
 */
sealed class KelmaNoteTypeEdit {
    data class Rename(val name: String) : KelmaNoteTypeEdit()

    data class SetCss(val css: String) : KelmaNoteTypeEdit()

    /** Template [index] (from 0) with a new name, front and back. */
    data class SetTemplate(val index: Int, val name: String, val front: String, val back: String) :
        KelmaNoteTypeEdit()

    /** A new, empty field at [position] (from 0), or last. */
    data class AddField @JvmOverloads constructor(val name: String, val position: Int? = null) : KelmaNoteTypeEdit()

    data class RenameField(val from: String, val to: String) : KelmaNoteTypeEdit()

    /** A field moved to [position] (from 0). */
    data class MoveField(val name: String, val position: Int) : KelmaNoteTypeEdit()

    /** A field and its contents in every note deleted; templates no longer show it. */
    data class DeleteField(val name: String) : KelmaNoteTypeEdit()

    /** A new card template, last: each note gets a card of it when its front shows something for the note. */
    data class AddTemplate(val name: String, val front: String, val back: String) : KelmaNoteTypeEdit()

    /** Template [index] (from 0) removed, and the cards it made deleted. */
    data class DeleteTemplate(val index: Int) : KelmaNoteTypeEdit()
}
