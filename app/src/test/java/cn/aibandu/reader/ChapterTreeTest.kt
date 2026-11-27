package cn.aibandu.reader

import org.junit.Assert.*
import org.junit.Test

class ChapterTreeTest {
    private fun tree(vararg depths:Int)=ChapterTree(depths.map{"第 $it 章"},depths.toList())
    @Test fun nestedTocBecomesTree() {
        val t=tree(0,1,2,1,0)
        assertArrayEquals(intArrayOf(-1,0,1,0,-1),t.parent)
        assertArrayEquals(intArrayOf(0,1,2,1,0),t.level)
        assertEquals(listOf(1,3),t.children[0])
        assertEquals(listOf(2),t.children[1])
        assertEquals(emptyList<Int>(),t.children[4])
        assertEquals(listOf(0,1),t.branches)
    }
    @Test fun skippedLevelsAreFlattenedNotIndentedTwice() {
        val t=tree(0,3,3,1,4)
        assertArrayEquals(intArrayOf(-1,0,0,0,3),t.parent)
        assertArrayEquals(intArrayOf(0,1,1,1,2),t.level)
    }
    @Test fun flatTocHasNoBranches() {
        val t=tree(0,0,0)
        assertEquals(emptyList<Int>(),t.branches)
        assertEquals(listOf(0,1,2),t.visible(emptySet()))
    }
    @Test fun foldedBranchHidesOnlyItsOwnDescendants() {
        val t=tree(0,1,1,0)
        assertEquals(listOf(0,1,2,3),t.visible(emptySet()))
        assertEquals(listOf(0,3),t.visible(setOf(0)))
        assertEquals(listOf(0,1,2,3),t.visible(setOf(1)))
    }
    @Test fun foldingANestedBranchKeepsSiblingsVisible() {
        val t=tree(0,1,2,2,1)
        assertEquals(listOf(0,1,2,3,4),t.visible(emptySet()))
        assertEquals(listOf(0,1,4),t.visible(setOf(1)))
        assertEquals(listOf(0,1,4),t.visible(setOf(1,2)))
    }
    @Test fun searchIgnoresFolding() {
        val t=ChapterTree(listOf("第一章 起点","第一节 清晨","第二节 归途"),listOf(0,1,1))
        assertEquals(listOf(0,1,2),t.matches("第"))
        assertEquals(listOf(2),t.matches("归途"))
        assertEquals(emptyList<Int>(),t.matches(""))
    }
    @Test fun ancestorsExposeThePathToReveal() {
        val t=tree(0,1,2)
        assertEquals(listOf(1,0),t.ancestors(2))
        assertEquals(listOf(0),t.ancestors(1))
        assertEquals(emptyList<Int>(),t.ancestors(0))
        assertEquals(emptyList<Int>(),t.ancestors(-1))
        assertEquals(emptyList<Int>(),t.ancestors(9))
    }
    @Test fun emptyAndSingleChapterBooksAreSafe() {
        val empty=ChapterTree(emptyList(),emptyList())
        assertEquals(0,empty.parent.size)
        assertEquals(emptyList<Int>(),empty.visible(emptySet()))
        val one=tree(0)
        assertArrayEquals(intArrayOf(-1),one.parent)
        assertEquals(emptyList<Int>(),one.branches)
    }
}
