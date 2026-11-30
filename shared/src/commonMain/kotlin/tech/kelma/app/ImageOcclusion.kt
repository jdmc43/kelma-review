package tech.kelma.app

/**
 * Image occlusion notes keep their masks in a cloze field, one `{{cN::image-occlusion:SHAPE:key=value:…}}`
 * entry per shape. Coordinates are fractions of the image (older notes may use pixels). This renders
 * them as an SVG layer over the image: the shapes of the card being asked are covered on the question
 * and outlined on the answer; the other shapes stay covered only when the note hides all ("oi=1").
 */
internal data class OcclusionShape(
    val ordinal: Int,
    val kind: String,
    val properties: Map<String, String>,
) {
    val hidesInactive: Boolean get() = properties["oi"] == "1"

    fun number(key: String): Double? = properties[key]?.toDoubleOrNull()
}

internal object ImageOcclusion {
    private val Entry = Regex("""\{\{c(\d+)::image-occlusion:([a-z]+)((?::[^}]*)?)\}\}""", RegexOption.IGNORE_CASE)
    private val ClozeField = Regex("""\{\{\s*cloze\s*:\s*([^}]+?)\s*\}\}""", RegexOption.IGNORE_CASE)
    private val ImageTag = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)

    /** The occlusion field's name when this note is an image occlusion note, else null. */
    fun occlusionField(questionFormat: String, fields: Map<String, String>): String? =
        ClozeField.findAll(questionFormat)
            .map { it.groupValues[1] }
            .firstOrNull { name -> Entry.containsMatchIn(fields[name].orEmpty()) }

    fun parse(value: String): List<OcclusionShape> = Entry.findAll(value).mapNotNull { match ->
        val ordinal = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
        OcclusionShape(ordinal, match.groupValues[2].lowercase(), properties(match.groupValues[3]))
    }.toList()

    /** Pairs separated by ':'; a segment without '=' belongs to the previous value (text may contain ':'). */
    private fun properties(raw: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        var lastKey: String? = null
        raw.split(':').filter { it.isNotEmpty() }.forEach { segment ->
            val equals = segment.indexOf('=')
            val key = lastKey
            if (equals > 0) {
                lastKey = segment.substring(0, equals).trim()
                result[segment.substring(0, equals).trim()] = segment.substring(equals + 1)
            } else if (key != null) {
                result[key] = result.getValue(key) + ":" + segment
            }
        }
        return result
    }

    fun render(
        fields: Map<String, String>,
        occlusionField: String,
        cardOrdinal: Int,
        answerSide: Boolean,
    ): String {
        val shapes = parse(fields[occlusionField].orEmpty())
        val target = cardOrdinal + 1
        val image = (fields["Image"]?.let { ImageTag.find(it)?.value }
            ?: fields.values.firstNotNullOfOrNull { ImageTag.find(it)?.value }).orEmpty()
        val pixelUnits = shapes.any { shape ->
            listOf("left", "top", "width", "height", "rx", "ry").any { (shape.number(it) ?: 0.0) > 1.0 }
        }
        val masks = shapes.joinToString("") { shape -> maskSvg(shape, shape.ordinal == target, answerSide) }
        val labels = shapes.filter { it.kind == "text" }.joinToString("") { textLabel(it, pixelUnits) }
        return buildString {
            fields["Header"]?.takeIf { it.isNotBlank() }?.let { append("<div class=kelma-io-header style=\"margin-bottom:10px\">$it</div>") }
            append("<div class=kelma-io-stage style=\"position:relative;display:inline-block;max-width:100%\">")
            // On the question the image must never show without its masks: the plain renderer (Browse,
            // desktop overlays) cannot draw them, so it leaves out images marked as masked.
            val masked = if (answerSide) "" else " data-kelma-masked=1"
            append(
                image.replace(
                    Regex("""<img\b""", RegexOption.IGNORE_CASE),
                    "<img class=kelma-io-image$masked style=\"display:block;max-width:100%;height:auto\"",
                ),
            )
            append("<svg class=kelma-io-masks")
            append(if (pixelUnits) " data-pixel-units=1 viewBox=\"0 0 1 1\"" else " viewBox=\"0 0 1 1\"")
            append(" preserveAspectRatio=none style=\"position:absolute;left:0;top:0;width:100%;height:100%\">")
            append(masks)
            append("</svg>")
            append(labels)
            append("</div>")
            if (pixelUnits) append(PixelUnitsScript)
            if (answerSide) {
                listOf("Back Extra", "Comments").forEach { name ->
                    fields[name]?.takeIf { it.isNotBlank() }?.let { append("<div class=kelma-io-extra style=\"margin-top:14px\">$it</div>") }
                }
            }
        }
    }

    private fun maskSvg(shape: OcclusionShape, active: Boolean, answerSide: Boolean): String {
        val style = when {
            active && answerSide -> "fill:none;stroke:#E8710A;stroke-width:2;stroke-dasharray:6 4"
            active -> "fill:#F28B82;stroke:#B3261E;stroke-width:2"
            shape.hidesInactive -> "fill:#FDE293;stroke:#8C6D1F;stroke-width:1"
            else -> return ""
        }
        val attributes = "class=\"kelma-io-mask${if (active) " active" else ""}\" style=\"$style\" " +
            "vector-effect=\"non-scaling-stroke\""
        return when (shape.kind) {
            "rect" -> "<rect x=\"${shape.n("left")}\" y=\"${shape.n("top")}\" width=\"${shape.n("width")}\" " +
                "height=\"${shape.n("height")}\" $attributes/>"
            "ellipse" -> {
                val rx = shape.number("rx") ?: 0.0
                val ry = shape.number("ry") ?: 0.0
                "<ellipse cx=\"${fmt((shape.number("left") ?: 0.0) + rx)}\" " +
                    "cy=\"${fmt((shape.number("top") ?: 0.0) + ry)}\" rx=\"${fmt(rx)}\" ry=\"${fmt(ry)}\" $attributes/>"
            }
            "polygon" -> shape.properties["points"]?.let { points ->
                "<polygon points=\"${escapeAttribute(points.trim())}\" $attributes/>"
            }.orEmpty()
            else -> ""
        }
    }

    private fun textLabel(shape: OcclusionShape, pixelUnits: Boolean): String {
        val text = shape.properties["text"]?.takeIf { it.isNotBlank() } ?: return ""
        val position = if (pixelUnits) {
            "left:${shape.n("left")}px;top:${shape.n("top")}px"
        } else {
            "left:${fmt((shape.number("left") ?: 0.0) * 100)}%;top:${fmt((shape.number("top") ?: 0.0) * 100)}%"
        }
        return "<div class=kelma-io-text style=\"position:absolute;$position;font-weight:600\">" +
            "${escapeText(text)}</div>"
    }

    private fun OcclusionShape.n(key: String): String = fmt(number(key) ?: 0.0)

    private fun fmt(value: Double): String {
        val rounded = kotlin.math.round(value * 100_000.0) / 100_000.0
        return if (rounded == kotlin.math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
    }

    private fun escapeAttribute(value: String): String = value.replace("&", "&amp;").replace("\"", "&quot;")

    private fun escapeText(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    // Older notes store pixel coordinates: size the mask layer to the image's own pixels once it loads.
    private const val PixelUnitsScript = "<script>(function(){var s=document.currentScript.previousElementSibling;" +
        "var svg=s&&s.querySelector('svg[data-pixel-units]');var img=s&&s.querySelector('img');if(!svg||!img)return;" +
        "function size(){if(img.naturalWidth)svg.setAttribute('viewBox','0 0 '+img.naturalWidth+' '+img.naturalHeight);}" +
        "if(img.complete)size();else img.addEventListener('load',size);})();</script>"
}
