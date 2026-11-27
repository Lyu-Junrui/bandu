package cn.aibandu.reader

/**
 * An EPUB table of contents describes hierarchy only through a depth number, and some books skip
 * levels (0, 2, 2, 1) or list everything flat. This normalises it into a stable tree and folds it.
 */
class ChapterTree(private val titles: List<String>, depths: List<Int>) {
    private val depth = IntArray(titles.size) { depths.getOrElse(it) { 0 } }
    val parent = IntArray(titles.size) { -1 }
    val level = IntArray(titles.size)
    val children: List<MutableList<Int>> = List(titles.size) { mutableListOf() }
    init {
        val stack = ArrayDeque<Int>()
        for (i in titles.indices) {
            while (stack.isNotEmpty() && depth[stack.last()] >= depth[i]) stack.removeLast()
            parent[i] = stack.lastOrNull() ?: -1
            level[i] = if (parent[i] < 0) 0 else level[parent[i]] + 1
            if (parent[i] >= 0) children[parent[i]].add(i)
            stack.addLast(i)
        }
    }
    /** Chapters that own sub-chapters, i.e. the ones that can be folded. */
    val branches: List<Int> get() = titles.indices.filter { children[it].isNotEmpty() }
    fun ancestors(index: Int): List<Int> {
        val out = mutableListOf<Int>()
        var p = if (index in titles.indices) parent[index] else -1
        while (p >= 0) { out.add(p); p = parent[p] }
        return out
    }
    /** Depth-first order with every folded branch's descendants left out. */
    fun visible(collapsed: Set<Int>): List<Int> {
        val out = mutableListOf<Int>()
        fun walk(i: Int) { out.add(i); if (i !in collapsed) children[i].forEach { walk(it) } }
        titles.indices.filter { parent[it] < 0 }.forEach { walk(it) }
        return out
    }
    /** Search always looks at the whole tree: a match inside a folded branch must still be findable. */
    fun matches(query: String): List<Int> =
        if (query.isEmpty()) emptyList() else titles.indices.filter { titles[it].contains(query, true) }
}
