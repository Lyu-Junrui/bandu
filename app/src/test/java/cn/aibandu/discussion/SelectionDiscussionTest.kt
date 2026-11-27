package cn.aibandu.discussion

import cn.aibandu.data.json
import cn.aibandu.data.obj
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class SelectionDiscussionTest {
    private fun book()=obj("title" to "测试书","segments" to listOf(
        obj("id" to "s0","text" to "前一段"),obj("id" to "s1","text" to "同一句。同一句。"),
        obj("id" to "s2","text" to "甲😀乙后半段"),obj("id" to "s3","text" to "后一段")
    ).json(),"chapters" to listOf(obj("title" to "第一章","start" to 0,"end" to 2),obj("title" to "第二章","start" to 2,"end" to 4)).json())
    private fun piece(id:String,start:Int,end:Int,text:String)=obj("id" to id,"start" to start,"end" to end,"text" to text)
    private fun capture(vararg pieces:org.json.JSONObject)=obj("pieces" to pieces.toList().json())
    @Test fun repeatedSentenceKeepsItsActualOffsetAndCreatesIndependentScopes() {
        val b=book();val c=capture(piece("s1",4,8,"同一句。"))
        val s=SelectionDiscussion.create(b,c)
        assertEquals(4,s.getJSONObject("from").getInt("offset"))
        assertEquals("同一句。",s.getString("quote"));assertEquals("第一章",s.getString("chapter"))
        assertNotEquals(s.getString("id"),SelectionDiscussion.create(b,c).getString("id"))
        assertEquals("selection",s.getString("type"))
    }
    @Test fun adjacentStylePiecesMergeAndCrossParagraphsKeepTheirSources() {
        val s=SelectionDiscussion.create(book(),capture(piece("s1",4,6,"同一"),piece("s1",6,8,"句。"),piece("s2",0,3,"甲😀")))
        val p=s.getJSONArray("pieces")
        assertEquals(2,p.length());assertEquals("同一句。",p.getJSONObject(0).getString("text"))
        assertEquals("同一句。\n甲😀",s.getString("quote"))
        assertEquals("第一章 — 第二章",s.getString("chapter"))
        assertEquals(3,s.getJSONObject("to").getInt("offset"))
    }
    @Test fun rejectsEmptyForgedReorderedAndGappedSelections() {
        val invalid=listOf(capture(),capture(piece("s1",0,3,"伪造文")),capture(piece("s1",0,99,"同一句。")),
            capture(piece("s2",0,1,"甲"),piece("s1",0,4,"同一句。")),
            capture(piece("s1",0,2,"同一"),piece("s1",4,8,"同一句。")),
            capture(piece("s0",0,3,"前一段"),piece("s2",0,1,"甲")),
            capture(piece("s1",0,4,"同一句。"),piece("s2",0,1,"甲")))
        invalid.forEach{c->assertThrows(IllegalArgumentException::class.java){SelectionDiscussion.create(book(),c)}}
    }
    @Test fun rejectsSplitSurrogateAndAcceptsWholeEmoji() {
        assertThrows(IllegalArgumentException::class.java){SelectionDiscussion.create(book(),capture(piece("s2",1,2,"\uD83D")))}
        assertEquals("😀",SelectionDiscussion.create(book(),capture(piece("s2",1,3,"😀"))).getString("quote"))
    }
    @Test fun sourcesIncludeWholeSelectedParagraphsThenImmediateNeighbors() {
        val b=book();val s=SelectionDiscussion.create(b,capture(piece("s1",4,8,"同一句。")))
        val sources=SelectionDiscussion.sources(b,s)
        assertEquals(listOf("s1","s0","s2"),sources.map{it.getString("id")})
        assertEquals("同一句。同一句。",sources[0].getString("text"))
        assertFalse(sources.any{it.getString("id")=="s3"})
    }
    @Test fun selectingAcrossImageOnlySegmentsDoesNotTreatImageAsMissingText() {
        val b=book();b.getJSONArray("segments").getJSONObject(1).put("text","")
        val s=SelectionDiscussion.create(b,capture(piece("s0",0,3,"前一段"),piece("s2",0,3,"甲😀")))
        assertEquals("前一段\n甲😀",s.getString("quote"))
    }
}
