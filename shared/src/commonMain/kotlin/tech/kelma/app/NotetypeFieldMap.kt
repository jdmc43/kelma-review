package tech.kelma.app

import kotlinx.serialization.Serializable

/**
 * How a note type's fields moved since its synced version: [positions] gives, for each current field, its
 * position among the [baseFields] synced fields, or null for a field added since. Notes are positional, so
 * adding, deleting or reordering fields rewrites every note of the type with [apply]; discarding the change
 * brings them back with [revert].
 */
@Serializable
data class NotetypeFieldMap(val baseFields: Int, val positions: List<Int?>) {
    val isIdentity: Boolean get() = positions == List(baseFields) { it }

    /** A note's fields in the new layout (a missing old field reads as empty). */
    fun apply(fields: List<String>): List<String> = positions.map { old -> old?.let(fields::getOrNull).orEmpty() }

    /**
     * A note's fields back in the synced layout: moved fields return, and deleted ones come back from
     * [synced] (the note as KelmaSync has it), or empty for a note KelmaSync doesn't have.
     */
    fun revert(fields: List<String>, synced: List<String>?): List<String> = List(baseFields) { base ->
        val current = positions.indexOf(base)
        if (current >= 0) fields.getOrNull(current).orEmpty() else synced?.getOrNull(base).orEmpty()
    }

    /** This change followed by [next], whose positions refer to this change's fields. */
    fun then(next: NotetypeFieldMap): NotetypeFieldMap =
        NotetypeFieldMap(baseFields, next.positions.map { position -> position?.let(positions::getOrNull) })

    companion object {
        fun identity(fields: Int) = NotetypeFieldMap(fields, List(fields) { it })
    }
}
