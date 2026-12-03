package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val NodeWidth = 150.dp
private val NodeHeight = 46.dp

/**
 * The desktop prerequisite graph, laid out as on the Synapdeck slide: prerequisites below, the cards they unlock
 * above, arrows from each prerequisite up to the card that waits for it. Borders show each card's state (passed,
 * failed, new); waiting cards have a dashed border, so the dashed boundary is the review frontier.
 */
@Composable
internal fun PrerequisiteGraphView(
    graph: PrerequisiteGraph,
    onOpen: (PrerequisiteCard) -> Unit,
    modifier: Modifier = Modifier,
) {
    val border = KelmaDesktopColors.Border
    val arrow = KelmaDesktopColors.TextMuted
    BoxWithConstraints(modifier.testTag("prerequisite-graph")) {
        val perLayer = graph.nodes.groupBy(PrerequisiteGraphNode::layer)
        val rowHeight = maxHeight / graph.layerCount.coerceAtLeast(1)
        fun centre(node: PrerequisiteGraphNode): Pair<Dp, Dp> {
            val count = perLayer.getValue(node.layer).size
            val x = maxWidth * ((node.position + 0.5f) / count)
            val y = maxHeight - rowHeight * (node.layer + 0.5f)
            return x to y
        }
        val centres = graph.nodes.associate { it.card.key to centre(it) }
        Canvas(Modifier.fillMaxSize()) {
            graph.edges.forEach { edge ->
                val (fromX, fromY) = centres[edge.prerequisite] ?: return@forEach
                val (toX, toY) = centres[edge.dependent] ?: return@forEach
                val start = Offset(fromX.toPx(), fromY.toPx() - NodeHeight.toPx() / 2)
                val end = Offset(toX.toPx(), toY.toPx() + NodeHeight.toPx() / 2)
                drawLine(arrow, start, end, strokeWidth = 1.5.dp.toPx())
                val head = 6.dp.toPx()
                drawLine(arrow, end, Offset(end.x - head, end.y + head), strokeWidth = 1.5.dp.toPx())
                drawLine(arrow, end, Offset(end.x + head, end.y + head), strokeWidth = 1.5.dp.toPx())
            }
        }
        graph.nodes.forEach { node ->
            val (x, y) = centres.getValue(node.card.key)
            GraphNode(
                node,
                border = border,
                onClick = { onOpen(node.card) },
                modifier = Modifier.offset(x - NodeWidth / 2, y - NodeHeight / 2),
            )
        }
    }
}

@Composable
private fun GraphNode(node: PrerequisiteGraphNode, border: Color, onClick: () -> Unit, modifier: Modifier) {
    val color = prerequisiteStateColor(node.card.state)
    val waiting = node.card.state == PrerequisiteCardState.Waiting
    Box(
        modifier.size(NodeWidth, NodeHeight)
            .clickable(enabled = node.card.cardId != null, onClick = onClick)
            .semantics { contentDescription = "${node.card.front}: ${node.card.state.label}" },
    ) {
        Surface(
            Modifier.fillMaxSize(),
            color = KelmaDesktopColors.Surface,
            shape = RoundedCornerShape(8.dp),
            border = when {
                waiting -> null
                node.focus -> BorderStroke(2.5.dp, KelmaDesktopColors.Gold)
                else -> BorderStroke(1.5.dp, color)
            },
        ) {}
        if (waiting) {
            Canvas(Modifier.fillMaxSize()) {
                drawRoundRect(
                    color = if (node.focus) KelmaDesktopColors.Gold else border,
                    size = Size(size.width, size.height),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
                )
            }
        }
        Text(
            node.card.front,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 8.dp),
            color = if (waiting) KelmaDesktopColors.TextMuted else KelmaDesktopColors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = if (node.focus) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
