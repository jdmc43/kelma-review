package tech.kelma.app

/**
 * One side of a card template as blocks the card designer can show and edit. It is still ordinary Anki
 * template HTML: [html] gives back the template, and an unedited block keeps its original markup ([DesignBlock.source])
 * byte for byte, so opening and saving a template changes nothing, and editing one block changes only that block.
 * Markup the designer has no block for stays as a [CustomBlock].
 */
data class CardLayout(val blocks: List<DesignBlock>, val trailing: String = "") {
    fun html(): String = buildString {
        blocks.forEach { block ->
            append(block.lead)
            append(block.html)
        }
        append(trailing)
    }

    /** Replaces the block at [index]; the new block is rendered from its settings. */
    fun replace(index: Int, block: DesignBlock): CardLayout =
        copy(blocks = blocks.mapIndexed { i, old -> if (i == index) block.edited(old.lead) else old })

    fun insert(index: Int, block: DesignBlock): CardLayout {
        val at = index.coerceIn(0, blocks.size)
        val lead = if (at == 0 && blocks.isEmpty()) "" else "\n"
        val shifted = blocks.toMutableList()
        if (at == 0 && shifted.isNotEmpty() && shifted[0].lead.isEmpty()) shifted[0] = shifted[0].withLead("\n")
        shifted.add(at, block.edited(if (at == 0) "" else lead))
        return copy(blocks = shifted)
    }

    fun remove(index: Int): CardLayout = copy(blocks = blocks.filterIndexed { i, _ -> i != index })

    /** Moves a block; it is rendered from its settings, so a bare `{{Field}}` can't run into a neighbour. */
    fun move(from: Int, to: Int): CardLayout {
        if (from !in blocks.indices || to !in blocks.indices || from == to) return this
        val reordered = blocks.toMutableList()
        val block = reordered.removeAt(from)
        reordered.add(to, block.edited(if (block.lead.isEmpty()) "\n" else block.lead))
        return copy(blocks = reordered)
    }

    companion object {
        fun parse(template: String): CardLayout = CardLayoutParser(template).parse()
    }
}

/** A block of a [CardLayout]. [lead] is the whitespace and `<br>`s before it, kept as written. */
sealed class DesignBlock {
    abstract val lead: String

    /** The block's markup as found in the template; null once the block was edited. */
    abstract val source: String?

    /** The block's markup built from its settings. */
    abstract fun render(): String

    val html: String get() = source ?: render()

    internal abstract fun withLead(lead: String): DesignBlock

    /** This block as edited: rendered from its settings from now on. */
    internal abstract fun edited(lead: String = this.lead): DesignBlock
}

/** An element wrapping a block, with its attributes other than `style` kept as they were. */
data class BlockWrapper(val tag: String = "div", val attributes: List<HtmlAttribute> = emptyList()) {
    fun open(style: BlockStyle): String = buildString {
        append('<').append(tag)
        attributes.forEach { append(' ').append(it.html()) }
        val css = style.css()
        if (css.isNotEmpty()) append(" style=\"").append(escapeHtml(css)).append('"')
        append('>')
    }

    fun close(): String = "</$tag>"
}

data class HtmlAttribute(val name: String, val value: String?) {
    fun html(): String = if (value == null) name else "$name=\"${escapeHtml(value)}\""
}

/**
 * A field shown on the card. [filter] is everything before the field's name in the reference, kept as
 * written (`cloze:`, `text:`, `furigana:`, `tts en_US:` …). [onlyWhen] names the field that must have
 * content for the block to show (`{{#Field}}…{{/Field}}`); usually the block's own field, so an empty field
 * leaves no gap. [wrapper] is null for a bare `{{Field}}`.
 */
data class FieldBlock(
    val field: String,
    val filter: String = "",
    val style: BlockStyle = BlockStyle(),
    val onlyWhen: String? = null,
    val wrapper: BlockWrapper? = null,
    override val lead: String = "",
    override val source: String? = null,
) : DesignBlock() {
    val isCloze: Boolean get() = filter.trim().equals("cloze:", ignoreCase = true)

    override fun render(): String {
        val element = wrapper ?: BlockWrapper()
        val shown = "${element.open(style)}{{$filter$field}}${element.close()}"
        return if (onlyWhen != null) "{{#$onlyWhen}}$shown{{/$onlyWhen}}" else shown
    }

    override fun withLead(lead: String) = copy(lead = lead)
    override fun edited(lead: String) = copy(lead = lead, source = null)
}

/** Fixed text on the card, such as a label or an instruction. */
data class TextBlock(
    val text: String,
    val style: BlockStyle = BlockStyle(),
    val wrapper: BlockWrapper? = null,
    override val lead: String = "",
    override val source: String? = null,
) : DesignBlock() {
    override fun render(): String {
        val element = wrapper ?: BlockWrapper()
        return "${element.open(style)}${escapeHtml(text)}${element.close()}"
    }

    override fun withLead(lead: String) = copy(lead = lead)
    override fun edited(lead: String) = copy(lead = lead, source = null)
}

/** `{{type:Field}}`: the answer box (question) and the comparison (answer). [mode] is "", "nc:" or "cloze:". */
data class TypeAnswerBlock(
    val field: String,
    val mode: String = "",
    override val lead: String = "",
    override val source: String? = null,
) : DesignBlock() {
    override fun render(): String = "{{type:$mode$field}}"
    override fun withLead(lead: String) = copy(lead = lead)
    override fun edited(lead: String) = copy(lead = lead, source = null)
}

/** `{{FrontSide}}`: the question shown again above the answer. */
data class FrontSideBlock(override val lead: String = "", override val source: String? = null) : DesignBlock() {
    override fun render(): String = "{{FrontSide}}"
    override fun withLead(lead: String) = copy(lead = lead)
    override fun edited(lead: String) = copy(lead = lead, source = null)
}

/** A horizontal rule. The answer divider (`id=answer`) marks where the answer starts. */
data class DividerBlock(
    val answer: Boolean = true,
    override val lead: String = "",
    override val source: String? = null,
) : DesignBlock() {
    override fun render(): String = if (answer) "<hr id=answer>" else "<hr>"
    override fun withLead(lead: String) = copy(lead = lead)
    override fun edited(lead: String) = copy(lead = lead, source = null)
}

/** Template markup the designer shows as it is: scripts, conditional groups, hand-written layouts. */
data class CustomBlock(
    val markup: String,
    override val lead: String = "",
) : DesignBlock() {
    override val source: String get() = markup
    override fun render(): String = markup
    override fun withLead(lead: String) = copy(lead = lead)
    override fun edited(lead: String) = copy(lead = lead)
}
