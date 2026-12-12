package tech.kelma.app

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A part of the Options screen, named by what the learner is looking for; each platform shows it in the section
 * that holds those settings. The ids are part of the assistant's contract (`open_in_app`) and of the help
 * topics (`docs/HELP.md`), so keep them stable.
 */
internal enum class OptionsSectionId(val id: String, val title: String) {
    Appearance("appearance", "Appearance"),
    StudyDay("study-day", "Account study day"),
    DailyLimits("daily-limits", "Daily limits"),
    LearningSteps("learning-steps", "Learning steps"),
    DisplayOrder("display-order", "Display order"),
    Retention("retention", "Desired retention"),
    Scheduler("scheduler", "Scheduler"),
    Burying("burying", "Burying"),
    Prerequisites("prerequisites", "Prerequisites"),
    AudioAndTimer("audio-and-timer", "Audio and timer"),
    Presets("presets", "Presets"),
    ;

    companion object {
        val ids: List<String> = entries.map(OptionsSectionId::id)

        fun of(id: String): OptionsSectionId? = entries.firstOrNull { it.id == id.trim().lowercase() }
    }
}

/**
 * A place in Kelma Review the learner can be taken to: from an assistant proposal ("Open") or a help topic. Places
 * are plain data, so a saved chat can still open them.
 */
@Serializable
internal sealed interface AppPlace {
    /** What going there does, e.g. "Open Options › Daily limits for “German”". */
    val title: String

    /** The button that goes there. */
    val action: String get() = "Open"

    @Serializable
    @SerialName("options")
    data class Options(val section: String? = null, val deck: String? = null) : AppPlace {
        val sectionId: OptionsSectionId? get() = section?.let(OptionsSectionId::of)
        override val title: String
            get() = "Open Options" + sectionId?.let { " › ${it.title}" }.orEmpty() + deck?.let { " for “$it”" }.orEmpty()
    }

    @Serializable
    @SerialName("browse")
    data class Browse(val query: String) : AppPlace {
        override val title: String get() = if (query.isBlank()) "Open Browse" else "Open Browse: $query"
    }

    /** The Add screen; a plugin may fill it in with a note type, fields (by name) and tags. */
    @Serializable
    @SerialName("add")
    data class Add(
        val deck: String? = null,
        val notetypeId: Long? = null,
        val fields: Map<String, String> = emptyMap(),
        val tags: List<String> = emptyList(),
    ) : AppPlace {
        override val title: String get() = "Open Add" + deck?.let { " for “$it”" }.orEmpty()
    }

    @Serializable
    @SerialName("note_types")
    data class NoteTypes(val notetypeId: Long? = null, val name: String? = null) : AppPlace {
        override val title: String get() = "Open Note types" + name?.let { " › $it" }.orEmpty()
    }

    @Serializable
    @SerialName("stats")
    data object Stats : AppPlace {
        override val title: String get() = "Open Stats"
    }

    @Serializable
    @SerialName("sync_log")
    data object SyncLog : AppPlace {
        override val title: String get() = "Open the sync log"
    }

    @Serializable
    @SerialName("import")
    data object Import : AppPlace {
        override val title: String get() = "Import a file"
        override val action: String get() = "Choose a file…"
    }

    @Serializable
    @SerialName("tutorial")
    data object Tutorial : AppPlace {
        override val title: String get() = "Start the guided review"
        override val action: String get() = "Start"
    }

    companion object {
        /** The `place` values of the assistant's `open_in_app` tool. */
        val names: List<String> = listOf("options", "browse", "add", "note_types", "stats", "sync_log", "import", "tutorial")

        /**
         * A place written as in the help topics: the place name, then its detail (an Options section, a Browse
         * search, a deck for Add, a note type name). Null when the name is unknown.
         */
        fun parse(text: String): AppPlace? {
            val name = text.trim().substringBefore(' ')
            val detail = text.trim().substringAfter(' ', "").trim().ifEmpty { null }
            return when (name) {
                "options" -> Options(detail?.let { OptionsSectionId.of(it)?.id ?: return null })
                "browse" -> Browse(detail.orEmpty())
                "add" -> Add(detail)
                "note_types" -> NoteTypes(name = detail)
                "stats" -> Stats
                "sync_log" -> SyncLog
                "import" -> Import
                "tutorial" -> Tutorial
                else -> null
            }
        }
    }
}

