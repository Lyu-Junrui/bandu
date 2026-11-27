package cn.aibandu.reader

import cn.aibandu.data.obj
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class FullTextSearchTest {
    private fun book(vararg text:String)=obj("title" to "测试书", "segments" to JSONArray(text.mapIndexed{i,t->obj("id" to "s$i","text" to t)}),"chapters" to JSONArray())
    @Test fun repeatedAndOverlappingHitsKeepOriginalOffsets() {
        val hits=FullTextSearch(book("香蕉香蕉。哈哈哈")).search("哈哈")
        assertEquals(listOf(5,6),hits.map{it.offset})
        assertEquals(listOf(0,2),FullTextSearch(book("香蕉香蕉。")).search("香蕉").map{it.offset})
    }
    @Test fun trimsQueryIgnoresCaseAndKeepsOriginalSentence() {
        val hits=FullTextSearch(book("先读。DeepSeek gives DEEPSEEK. 后读。")).search(" deepseek ")
        assertEquals(listOf(3,18),hits.map{it.offset})
        assertEquals("DeepSeek gives DEEPSEEK.",hits.first().snippet)
        assertEquals("DeepSeek",hits.first().snippet.substring(hits.first().matchStart,hits.first().matchEnd))
    }
    @Test fun blankMissingImagesAndParagraphBoundaryDoNotMatch() {
        val index=FullTextSearch(book("", "甲乙", "丙丁"))
        assertTrue(index.search("  ").isEmpty());assertTrue(index.search("不存在").isEmpty());assertTrue(index.search("乙丙").isEmpty())
    }
    @Test fun usesMostSpecificChapterAndFallsBackToBookTitle() {
        val b=book("甲","乙","丙","丁")
        b.put("chapters",JSONArray().put(obj("title" to "全篇","start" to 0,"end" to 3,"depth" to 0)).put(obj("title" to "子章","start" to 1,"end" to 2,"depth" to 1)))
        assertEquals("子章",FullTextSearch(b).search("乙").single().chapter)
        assertEquals("全篇",FullTextSearch(b).search("丙").single().chapter)
        assertEquals("测试书",FullTextSearch(b).search("丁").single().chapter)
    }
    @Test fun emojiAndLongContextKeepExactUtf16Position() {
        val text="😀"+"前".repeat(150)+"关键词"+"后".repeat(150)
        val hit=FullTextSearch(book(text)).search("关键词").single()
        assertEquals(152,hit.offset);assertEquals("关键词",hit.snippet.substring(hit.matchStart,hit.matchEnd));assertTrue(hit.snippet.length<180)
        val adjacent=FullTextSearch(book("😀".repeat(90)+"关键词"+"😀".repeat(90))).search("关键词").single()
        assertFalse(adjacent.snippet.any{it=='\uFFFD'})
        assertFalse(adjacent.snippet.first().isLowSurrogate());assertFalse(adjacent.snippet.last().isHighSurrogate())
    }
    @Test fun allResultsRemainAvailableBeyondFirstBatch() {
        val hits=FullTextSearch(book(*Array(250){"找回内容。"})).search("内容")
        assertEquals(250,hits.size);assertEquals("s249",hits.last().segment);assertEquals(2,hits.last().offset)
    }
    @Test fun cancellationStopsScanning() {
        var checks=0
        val hits=FullTextSearch(book("词".repeat(10000))).search("词"){++checks>5}
        assertTrue(checks>5);assertTrue(hits.size<10000)
    }
    @Test fun millionDenseHitsRemainAvailableWithoutEagerContextCopies() {
        val hits=FullTextSearch(book("a".repeat(1_000_000))).search("a")
        assertEquals(1_000_000,hits.size)
        assertEquals(999_999,hits.last().offset)
        assertEquals("a",hits.last().snippet.substring(hits.last().matchStart,hits.last().matchEnd))
    }
}
