package tech.kelma.app

/**
 * Card prerequisites. A link "A → B" says card A must be answered correctly before card B is studied. A card
 * **waits** (the queue leaves it out) while one of its prerequisites hasn't been answered correctly on its latest
 * review, or waits itself. Suspended or deleted prerequisites are ignored, links inside a cycle are ignored, and a
 * deck with prerequisites switched off never holds its cards back (the dependent card's deck decides). A link made
 * only until B is learned (a learning path's) counts while B has never been answered.
 *
 * Every Kelma surface computes the same frontier: KelmaSync (`internal/frontier`), the web and Immersion
 * (`review-core/frontier.js`) and the Anki add-on check the same fixture, `kelma-frontier-cases.v1.json`.
 */
data class CardKey(val noteGuid: String, val ord: Int) : Comparable<CardKey> {
    override fun compareTo(other: CardKey): Int =
        compareValuesBy(this, other, CardKey::noteGuid, CardKey::ord)
}

/** Two cards have one link: a set of links holds one a pair, whichever its kind ([untilLearned]). */
data class CardLink(val prerequisite: CardKey, val dependent: CardKey, val untilLearned: Boolean = false) {
    override fun equals(other: Any?): Boolean =
        other is CardLink && prerequisite == other.prerequisite && dependent == other.dependent

    override fun hashCode(): Int = 31 * prerequisite.hashCode() + dependent.hashCode()
}

/** A card's latest rating, after undone answers and schedule resets are left out. */
internal enum class FrontierAnswer { None, Again, Pass }

internal data class FrontierCard(
    val answer: FrontierAnswer,
    val suspended: Boolean = false,
    /** The card's deck has prerequisites switched on (the default). */
    val deckOn: Boolean = true,
)

internal enum class BlockReason { Waiting, New, Again }

internal data class Blocker(val card: CardKey, val reason: BlockReason)

/** The waiting cards of one collection state, each with the prerequisites that hold it back. */
internal class ReviewFrontier(val waiting: Map<CardKey, List<Blocker>>) {
    fun isWaiting(card: CardKey): Boolean = card in waiting

    companion object {
        val Empty = ReviewFrontier(emptyMap())

        /** [cards] holds the existing cards that links name; a missing card no longer exists. */
        fun compute(links: Collection<CardLink>, cards: Map<CardKey, FrontierCard>): ReviewFrontier {
            if (links.isEmpty()) return Empty
            val graph = FrontierGraph(links)
            val states = graph.nodes.map { cards[it] }
            val waits = graph.evaluate(states)
            val waiting = buildMap {
                waits.forEachIndexed { node, waitsHere ->
                    if (!waitsHere) return@forEachIndexed
                    put(graph.nodes[node], graph.blockers(node, states, waits))
                }
            }
            return ReviewFrontier(waiting)
        }
    }
}

/** The links as a graph: sorted endpoints, links outside cycles, and a topological order over them. */
private class FrontierGraph(links: Collection<CardLink>) {
    val nodes: List<CardKey> = links.flatMap { listOf(it.prerequisite, it.dependent) }.distinct().sorted()
    private val index: Map<CardKey, Int> = nodes.withIndex().associate { (i, key) -> key to i }
    private val successors: List<List<Int>> = List(nodes.size) { mutableListOf<Int>() }.also { lists ->
        links.distinct().forEach { link ->
            lists[index.getValue(link.prerequisite)].add(index.getValue(link.dependent))
        }
        lists.forEach { it.sort() }
    }
    /** Links that hold the dependent back only while it is new (a plain link between the cards counts instead). */
    private val untilLearned: Set<CardLink> =
        links.groupBy { it }.filterValues { same -> same.all(CardLink::untilLearned) }.keys
    private val prerequisites: List<List<Int>>
    private val order: List<Int>

    init {
        val component = components()
        val kept = List(nodes.size) { mutableListOf<Int>() }
        val indegree = IntArray(nodes.size)
        successors.forEachIndexed { node, next ->
            next.forEach { dependent ->
                if (component[node] != component[dependent]) {
                    kept[dependent].add(node)
                    indegree[dependent]++
                }
            }
        }
        prerequisites = kept
        val ready = nodes.indices.filterTo(mutableListOf()) { indegree[it] == 0 }
        order = buildList {
            while (ready.isNotEmpty()) {
                val node = ready.removeAt(ready.lastIndex)
                add(node)
                successors[node].forEach { dependent ->
                    if (component[node] != component[dependent] && --indegree[dependent] == 0) ready.add(dependent)
                }
            }
        }
    }

    fun evaluate(states: List<FrontierCard?>): BooleanArray {
        val waiting = BooleanArray(nodes.size)
        order.forEach { node ->
            val card = states[node] ?: return@forEach
            if (card.suspended || !card.deckOn) return@forEach
            waiting[node] = prerequisites[node].any { prerequisite ->
                val blocker = states[prerequisite]
                blocker != null && !blocker.suspended && !spent(prerequisite, node, card) &&
                    (waiting[prerequisite] || blocker.answer != FrontierAnswer.Pass)
            }
        }
        return waiting
    }

    fun blockers(node: Int, states: List<FrontierCard?>, waiting: BooleanArray): List<Blocker> =
        prerequisites[node].mapNotNull { prerequisite ->
            val blocker = states[prerequisite]
            when {
                blocker == null || blocker.suspended || spent(prerequisite, node, states[node]) -> null
                waiting[prerequisite] -> Blocker(nodes[prerequisite], BlockReason.Waiting)
                blocker.answer == FrontierAnswer.None -> Blocker(nodes[prerequisite], BlockReason.New)
                blocker.answer == FrontierAnswer.Again -> Blocker(nodes[prerequisite], BlockReason.Again)
                else -> null
            }
        }

    /** A link until learned whose dependent has been answered. */
    private fun spent(prerequisite: Int, dependent: Int, card: FrontierCard?): Boolean =
        untilLearned.isNotEmpty() && card != null && card.answer != FrontierAnswer.None &&
            CardLink(nodes[prerequisite], nodes[dependent]) in untilLearned

    /** Strongly connected components (iterative Tarjan, so long chains need no deep recursion). */
    private fun components(): IntArray {
        val unvisited = -1
        val visitIndex = IntArray(nodes.size) { unvisited }
        val low = IntArray(nodes.size)
        val onStack = BooleanArray(nodes.size)
        val component = IntArray(nodes.size)
        val stack = mutableListOf<Int>()
        var counter = 0
        var count = 0
        nodes.indices.forEach { root ->
            if (visitIndex[root] != unvisited) return@forEach
            val work = mutableListOf<IntArray>() // [node, next successor]
            fun visit(node: Int) {
                visitIndex[node] = counter
                low[node] = counter++
                stack.add(node)
                onStack[node] = true
                work.add(intArrayOf(node, 0))
            }
            visit(root)
            while (work.isNotEmpty()) {
                val frame = work.last()
                val node = frame[0]
                if (frame[1] < successors[node].size) {
                    val next = successors[node][frame[1]++]
                    if (visitIndex[next] == unvisited) {
                        visit(next)
                    } else if (onStack[next]) {
                        low[node] = minOf(low[node], visitIndex[next])
                    }
                    continue
                }
                work.removeAt(work.lastIndex)
                work.lastOrNull()?.let { parent -> low[parent[0]] = minOf(low[parent[0]], low[node]) }
                if (low[node] == visitIndex[node]) {
                    do {
                        val member = stack.removeAt(stack.lastIndex)
                        onStack[member] = false
                        component[member] = count
                    } while (member != node)
                    count++
                }
            }
        }
        return component
    }
}
